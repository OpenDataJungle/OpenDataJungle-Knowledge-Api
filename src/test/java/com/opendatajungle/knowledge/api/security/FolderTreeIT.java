package com.opendatajungle.knowledge.api.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.opendatajungle.knowledge.api.business.model.Folder;
import com.opendatajungle.knowledge.api.infra.entity.ResourceEntity;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class FolderTreeIT extends AccessControlTestBase {
    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Test
    @DisplayName("update : Move requires write access on new parent")
    void move_shouldBeRejected_withoutWriteAccessToTheNewParent() throws Exception {
        // Given
        joinGroup(TEAM_GROUP_ID, BOB_ID, true, true);
        joinGroup(ROOT_GROUP_ID, BOB_ID, true, false);
        String folderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);
        String restrictedId = createFolder(alice(), "restricted", "/", ROOT_GROUP_ID);

        // Pre-Checks: bob reads the new parent, so only the write access is missing
        mockMvc.perform(get(FOLDERS_PATH + "/" + restrictedId).with(bob())).andExpect(status().isOk());
        assertThat(completePathOf(folderId)).isEqualTo("/docs");

        // When & Then
        updateFolder(bob(), folderId, "docs", "/restricted", TEAM_GROUP_ID).andExpect(status().isNotFound());
        assertThat(completePathOf(folderId)).isEqualTo("/docs");
    }

    /**
     * A shared folder cannot be taken into a personal space: the group it is shared with would lose it silently.
     */
    @Test
    @DisplayName("update : Move into a personal space is refused")
    void move_shouldBeRejected_whenItWouldEnterThePersonalSpace() throws Exception {
        // Given: a subfolder and its resource, shared with bob
        joinGroup(TEAM_GROUP_ID, BOB_ID, true, true);
        openPersonalFolder(alice());
        String folderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);
        String childId = createFolder(alice(), "child", "/docs");
        String resourceId = createResource(alice(), "report", childId);

        // Pre-Checks
        assertThat(completePathOf(childId)).isEqualTo("/docs/child");
        assertThat(groupsOf(folderId)).containsExactly(TEAM_GROUP_ID);
        assertCanRead(bob(), childId, resourceId);

        // When & Then
        assertRejected(updateFolder(alice(), folderId, "docs", Folder.personalPathOf(ALICE_ID)), "FOLDER_PATH_RESERVED");

        // And nothing moved, so bob kept everything the pre-checks found
        assertThat(completePathOf(childId)).isEqualTo("/docs/child");
        assertThat(groupsOf(childId)).containsExactly(TEAM_GROUP_ID);
        assertCanRead(bob(), childId, resourceId);
    }

    /**
     * The name a hidden folder already holds must not be told apart from a free one.
     */
    @Test
    @DisplayName("update : Move into a hidden parent discloses nothing of its content")
    void move_shouldAnswerTheSame_whetherTheTargetExistsInAHiddenParentOrNot() throws Exception {
        // Given: two parents hidden from bob, each holding one folder
        joinGroup(TEAM_GROUP_ID, BOB_ID, true, true);
        String folderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);
        String restrictedId = createFolder(alice(), "restricted", "/", ROOT_GROUP_ID);
        createFolder(alice(), "salaries", "/restricted");
        String alicePersonalId = openPersonalFolder(alice());
        String alicePersonalPath = Folder.personalPathOf(ALICE_ID);
        createFolder(alice(), "salaries", alicePersonalPath);
        openPersonalFolder(bob());
        String bobPersonalFolderId = createFolder(bob(), "notes", Folder.personalPathOf(BOB_ID));

        // Pre-Checks: the target is taken in both parents, and bob sees neither of them
        assertThat(childNamesOf(restrictedId)).containsExactly("salaries");
        assertThat(childNamesOf(alicePersonalId)).containsExactly("salaries");
        mockMvc.perform(get(FOLDERS_PATH + "/" + restrictedId).with(bob())).andExpect(status().isNotFound());
        mockMvc.perform(get(FOLDERS_PATH + "/" + alicePersonalId).with(bob())).andExpect(status().isNotFound());

        // When & Then
        assertSameNotFound(
                updateFolder(bob(), folderId, "salaries", "/restricted", TEAM_GROUP_ID),
                updateFolder(bob(), folderId, "free", "/restricted", TEAM_GROUP_ID));
        assertSameNotFound(
                updateFolder(bob(), bobPersonalFolderId, "salaries", alicePersonalPath),
                updateFolder(bob(), bobPersonalFolderId, "free", alicePersonalPath));

        // And where bob may write, a taken name is still reported
        createFolder(alice(), "archive", "/docs");
        String draftId = createFolder(bob(), "draft", "/docs");
        assertRejected(updateFolder(bob(), draftId, "archive", "/docs", TEAM_GROUP_ID), "FOLDER_PATH_EXISTS");
    }

    @Test
    @DisplayName("delete : Folder holding an unwritable descendant is kept whole")
    void delete_shouldBeRejected_whenADescendantIsNotWritable() throws Exception {
        // Given: bob writes in /docs and /docs/shared, but not in the folder nested deeper
        joinGroup(TEAM_GROUP_ID, BOB_ID, true, true);
        String folderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);
        String sharedId = createFolder(alice(), "shared", "/docs");
        String hiddenId = createFolder(alice(), "salaries", "/docs/shared", ROOT_GROUP_ID);
        String resourceId = createResource(alice(), "payroll", hiddenId);

        // Pre-Checks
        assertThat(groupsOf(sharedId)).containsExactly(TEAM_GROUP_ID);
        assertThat(groupsOf(hiddenId)).containsExactly(ROOT_GROUP_ID);
        assertCannotRead(bob(), hiddenId, resourceId);

        // When
        ResultActions result = mockMvc.perform(delete(FOLDERS_PATH + "/" + folderId).with(bob()));

        // Then: refused, without telling what is hidden
        assertRejected(result, "FOLDER_CONTENT_ACCESS_DENIED");
        assertThat(result.andReturn().getResponse().getContentAsString()).doesNotContain("salaries", hiddenId, "/docs/shared", "payroll", resourceId);

        // And reading the descendant is not enough
        joinGroup(ROOT_GROUP_ID, BOB_ID, true, false);
        assertCanRead(bob(), hiddenId, resourceId);
        assertRejected(mockMvc.perform(delete(FOLDERS_PATH + "/" + folderId).with(bob())), "FOLDER_CONTENT_ACCESS_DENIED");

        // And nothing was deleted
        assertThat(completePathOf(folderId)).isEqualTo("/docs");
        assertThat(completePathOf(sharedId)).isEqualTo("/docs/shared");
        assertCanRead(alice(), hiddenId, resourceId);

        // And alice, who writes in the whole subtree, does delete it
        mockMvc.perform(delete(FOLDERS_PATH + "/" + folderId).with(alice())).andExpect(status().isOk());
        assertThat(rowCountOf("folder", hiddenId)).isZero();
        assertThat(rowCountOf("resource", resourceId)).isZero();
    }

    /**
     * A concurrent rename may leave a child whose path no longer matches its parent, yet the database still deletes it.
     */
    @Test
    @DisplayName("delete : Descendants are checked by parent, not by path")
    void delete_shouldBeRejected_whenTheUnwritableChildHasAStalePath() throws Exception {
        // Given
        joinGroup(TEAM_GROUP_ID, BOB_ID, true, true);
        String folderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);
        String hiddenId = createFolder(alice(), "salaries", "/docs", ROOT_GROUP_ID);
        jdbcTemplate.update("UPDATE knowledge.folder SET path = '/old', complete_path = '/old/salaries' WHERE id = ?::uuid", hiddenId);

        // Pre-Checks
        assertThat(childNamesOf(folderId)).containsExactly("salaries");
        assertThat(completePathOf(hiddenId)).isEqualTo("/old/salaries");

        // When & Then
        assertRejected(mockMvc.perform(delete(FOLDERS_PATH + "/" + folderId).with(bob())), "FOLDER_CONTENT_ACCESS_DENIED");
        assertThat(rowCountOf("folder", hiddenId)).isEqualTo(1);
    }

    @Test
    @DisplayName("update : A wildcard-looking name only matches itself")
    void update_shouldOnlyRelocateItsOwnDescendants_whenTheNameHoldsAWildcard() throws Exception {
        // Given
        String folderId = createFolder(alice(), "a_b", "/", TEAM_GROUP_ID);
        String childId = createFolder(alice(), "child", "/a_b");
        createFolder(alice(), "axb", "/", TEAM_GROUP_ID);
        String neighbourId = createFolder(alice(), "child", "/axb");

        // Pre-Checks
        assertThat(completePathOf(childId)).isEqualTo("/a_b/child");

        // When
        updateFolder(alice(), folderId, "renamed", "/", TEAM_GROUP_ID).andExpect(status().isOk());

        // Then
        assertThat(completePathOf(childId)).isEqualTo("/renamed/child");
        assertThat(completePathOf(neighbourId)).isEqualTo("/axb/child");
    }

    /**
     * Whether a hidden folder carries a group, or exists at all, must not show in the refusal.
     */
    @Test
    @DisplayName("create : Hidden parent discloses neither its groups nor its existence")
    void create_shouldAnswerNotFound_whateverTheGroupsOfTheHiddenParent() throws Exception {
        // Given
        joinGroup(TEAM_GROUP_ID, BOB_ID, true, true);
        String restrictedId = createFolder(alice(), "restricted", "/", ROOT_GROUP_ID);
        UUID foreignGroupId = UUID.randomUUID();

        // Pre-Checks: the first group is on the hidden parent, and bob may write with neither
        assertThat(groupsOf(restrictedId)).containsExactly(ROOT_GROUP_ID);
        assertThat(groupIdsOf(BOB_ID)).containsExactly(TEAM_GROUP_ID);

        // When & Then
        assertSameNotFound(
                requestFolder(bob(), "notes", "/restricted", ROOT_GROUP_ID),
                requestFolder(bob(), "notes", "/restricted", foreignGroupId));
        requestFolder(bob(), "notes", "/missing", ROOT_GROUP_ID).andExpect(status().isNotFound());
        assertThat(childNamesOf(restrictedId)).isEmpty();
    }

    @Test
    @DisplayName("delete : Owner deletes a subtree of the personal space")
    void delete_shouldRemoveTheSubtree_inThePersonalSpaceOfTheCaller() throws Exception {
        // Given
        openPersonalFolder(alice());
        String folderId = createFolder(alice(), "notes", Folder.personalPathOf(ALICE_ID));
        String childId = createFolder(alice(), "child", Folder.personalPathOf(ALICE_ID) + "/notes");

        // Pre-Checks
        assertThat(groupsOf(childId)).isEmpty();

        // When
        mockMvc.perform(delete(FOLDERS_PATH + "/" + folderId).with(alice())).andExpect(status().isOk());

        // Then
        assertThat(rowCountOf("folder", folderId)).isZero();
        assertThat(rowCountOf("folder", childId)).isZero();
    }

    @Test
    @DisplayName("update : Resources are neither loaded nor detached")
    void update_shouldLeaveTheResourcesOfTheSubtreeAlone() throws Exception {
        // Given
        String folderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);
        String childId = createFolder(alice(), "child", "/docs");
        String resourceId = createResource(alice(), "report", folderId);
        String childResourceId = createResource(alice(), "minutes", childId);
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);

        try {
            // Pre-Checks: the resources are attached, and reading a resource does count as a load
            assertThat(resourceNamesIn(folderId)).containsExactly("report");
            assertThat(resourceNamesIn(childId)).containsExactly("minutes");
            statistics.clear();
            mockMvc.perform(get(RESOURCES_PATH + "/" + resourceId).with(alice())).andExpect(status().isOk());
            assertThat(statistics.getEntityStatistics(ResourceEntity.class.getName()).getLoadCount()).isEqualTo(1);

            // When
            statistics.clear();
            updateFolder(alice(), folderId, "renamed", "/", TEAM_GROUP_ID).andExpect(status().isOk());

            // Then
            assertThat(completePathOf(childId)).isEqualTo("/renamed/child");
            assertThat(statistics.getEntityStatistics(ResourceEntity.class.getName()).getLoadCount()).isZero();
        } finally {
            statistics.setStatisticsEnabled(false);
        }
        assertThat(resourceNamesIn(folderId)).containsExactly("report");
        assertThat(resourceNamesIn(childId)).containsExactly("minutes");
        assertCanRead(alice(), childId, childResourceId);
    }

    private static void assertSameNotFound(ResultActions taken, ResultActions free) throws Exception {
        JsonNode takenBody = objectMapper.readTree(taken.andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString());
        JsonNode freeBody = objectMapper.readTree(free.andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString());
        assertThat(takenBody.get("code")).isNotNull().isEqualTo(freeBody.get("code"));
        assertThat(takenBody.get("message")).isNotNull().isEqualTo(freeBody.get("message"));
    }
}
