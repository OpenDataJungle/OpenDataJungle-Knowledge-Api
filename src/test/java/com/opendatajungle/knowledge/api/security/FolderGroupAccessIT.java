package com.opendatajungle.knowledge.api.security;

import com.opendatajungle.knowledge.api.business.model.Folder;
import com.opendatajungle.knowledge.api.client.dto.FolderRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class FolderGroupAccessIT extends AccessControlTestBase {
    /**
     * The folder of a resource decides who reaches it, whatever else the creation request names.
     * <p>
     * The rule itself is proven by the two access assertions at the end. The assertion that the named group gained
     * no folder is a migration guard, not a proof: group_permissions no longer exists on the request, so no mutation
     * of today's code can make it fail. What it still guards is the plausible wrong re-implementation -- attaching
     * the group named by the request to the folder of the resource, which would open the caller's personal space.
     */
    @Test
    @DisplayName("createResource : Only the folder of a resource shares it")
    void resource_shouldBeSharedByItsFolderOnly_whenTheRequestAlsoNamesAGroup() throws Exception {
        // Given: bob reads everything shared with the team
        joinGroup(TEAM_GROUP_ID, BOB_ID, true, false);
        String personalFolderId = openPersonalFolder(alice());
        String teamFolderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);

        // Pre-Checks: of the two folders, only one is shared with the group the requests below name
        assertThat(groupsOf(personalFolderId)).isEmpty();
        assertThat(foldersSharedWith(TEAM_GROUP_ID)).containsExactly(teamFolderId);

        // When: alice creates, in each folder, a resource whose request also names the team group
        String hiddenId = createResourceNamingTheTeamGroup(alice(), "diary", null);
        String sharedId = createResourceNamingTheTeamGroup(alice(), "report", teamFolderId);

        // Then: the named group gained no folder, so only the folder of each resource decides
        assertThat(foldersSharedWith(TEAM_GROUP_ID)).containsExactly(teamFolderId);
        assertCannotRead(bob(), personalFolderId, hiddenId);
        assertCanRead(bob(), teamFolderId, sharedId);
    }

    /**
     * The seeded root folder is reached by the members of the root group, and joining that group is what opens it.
     */
    @Test
    @DisplayName("Root folder is reached through its group")
    void seededRoot_shouldBeReachableOnlyThroughTheRootGroup() throws Exception {
        // Given: a folder shared with the team, so the listings below are never empty by accident
        joinGroup(TEAM_GROUP_ID, BOB_ID, true, false);
        String teamFolderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);
        UUID rootGroupId = groupIdNamed("root");

        // Pre-Checks: the root folder is shared with that group, alice is in it and bob is not
        assertThat(groupsOf(ROOT_FOLDER_ID)).containsExactly(rootGroupId);
        assertThat(groupIdsOf(ALICE_ID)).contains(rootGroupId);
        assertThat(groupIdsOf(BOB_ID)).doesNotContain(rootGroupId);
        mockMvc.perform(get(FOLDERS_PATH + "/" + ROOT_FOLDER_ID).with(alice())).andExpect(status().isOk());
        mockMvc.perform(get(FOLDERS_PATH + "/" + ROOT_FOLDER_ID).with(bob())).andExpect(status().isNotFound());
        assertThat(idsIn(get(FOLDERS_PATH).with(bob()), "id"))
                .contains(teamFolderId)
                .doesNotContain(ROOT_FOLDER_ID);

        // When: bob joins the root group as a reader
        joinGroup(ROOT_GROUP_ID, BOB_ID, true, false);

        // Then: the root folder opens to him, exactly as it already was to alice
        mockMvc.perform(get(FOLDERS_PATH + "/" + ROOT_FOLDER_ID).with(bob())).andExpect(status().isOk());
        assertThat(idsIn(get(FOLDERS_PATH).with(bob()), "id")).contains(ROOT_FOLDER_ID);
        assertThat(idsIn(get(FOLDERS_PATH).with(alice()), "id")).contains(ROOT_FOLDER_ID);
    }

    @Test
    @DisplayName("No folder group means no access")
    void folder_shouldBeUnreachable_withoutAnyOfItsGroups() throws Exception {
        // Given
        String folderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);
        String resourceId = createResource(alice(), "report", folderId);

        // Pre-Checks
        assertThat(groupsOf(folderId)).containsExactly(TEAM_GROUP_ID);
        assertCanRead(alice(), folderId, resourceId);

        // When & Then
        assertCannotRead(bob(), folderId, resourceId);
        assertCannotWrite(bob(), folderId, resourceId);
    }

    @Test
    @DisplayName("Membership without read grants nothing")
    void folder_shouldBeUnreachable_whenTheMembershipDoesNotGrantRead() throws Exception {
        // Given
        joinGroup(TEAM_GROUP_ID, BOB_ID, false, false);
        String folderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);
        String resourceId = createResource(alice(), "report", folderId);

        // Pre-Checks
        assertCanRead(alice(), folderId, resourceId);

        // When & Then
        assertCannotRead(bob(), folderId, resourceId);
        assertCannotWrite(bob(), folderId, resourceId);
    }

    @Test
    @DisplayName("Read membership is read only")
    void folder_shouldBeReadOnly_whenTheMembershipOnlyGrantsRead() throws Exception {
        // Given
        joinGroup(TEAM_GROUP_ID, BOB_ID, true, false);
        String folderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);
        String resourceId = createResource(alice(), "report", folderId);

        // Pre-Checks
        assertCanRead(alice(), folderId, resourceId);

        // When & Then
        assertCanRead(bob(), folderId, resourceId);
        assertCannotWrite(bob(), folderId, resourceId);
    }

    @Test
    @DisplayName("Write membership grants full write")
    void folder_shouldBeWritable_whenTheMembershipGrantsWrite() throws Exception {
        // Given
        joinGroup(TEAM_GROUP_ID, BOB_ID, true, true);
        String folderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);
        String resourceId = createResource(alice(), "report", folderId);

        // Pre-Checks
        assertCanRead(bob(), folderId, resourceId);
        assertThat(creatorOf("folder", folderId)).isEqualTo(ALICE_ID);
        assertThat(creatorOf("resource", resourceId)).isEqualTo(ALICE_ID);

        // When & Then: each write is accepted, and lands
        String draftFolderId = createFolder(bob(), "drafts", "/docs");
        String draftId = createResource(bob(), "draft", folderId);
        updateFolder(bob(), folderId, "renamed", "/", TEAM_GROUP_ID).andExpect(status().isOk());
        renameResource(bob(), resourceId).andExpect(status().isOk());
        mockMvc.perform(post(RESOURCES_PATH + "/" + resourceId + "/reprocess").with(bob())).andExpect(status().isOk());

        assertThat(completePathOf(folderId)).isEqualTo("/renamed");
        assertThat(completePathOf(draftFolderId)).isEqualTo("/renamed/drafts");
        assertThat(resourceNamesIn(folderId)).containsExactlyInAnyOrder("renamed", "draft");

        // And writing does not make him the creator
        assertThat(creatorOf("folder", folderId)).isEqualTo(ALICE_ID);
        assertThat(creatorOf("resource", resourceId)).isEqualTo(ALICE_ID);

        mockMvc.perform(delete(RESOURCES_PATH + "/" + resourceId).with(bob())).andExpect(status().isOk());
        mockMvc.perform(delete(FOLDERS_PATH + "/" + folderId).with(bob())).andExpect(status().isOk());

        // And the deletions really removed the rows, folder and subtree alike
        assertThat(rowCountOf("resource", resourceId)).isZero();
        assertThat(rowCountOf("resource", draftId)).isZero();
        assertThat(rowCountOf("folder", folderId)).isZero();
        assertThat(rowCountOf("folder", draftFolderId)).isZero();
    }

    @Test
    @DisplayName("Revoked membership removes creator access")
    void folder_shouldBecomeUnreachableForItsCreator_whenTheMembershipIsRevoked() throws Exception {
        // Given: bob created both the folder and the resource
        joinGroup(TEAM_GROUP_ID, BOB_ID, true, true);
        createFolder(alice(), "docs", "/", TEAM_GROUP_ID);
        String folderId = createFolder(bob(), "drafts", "/docs");
        String resourceId = createResource(bob(), "draft", folderId);

        // Pre-Checks
        assertCanRead(bob(), folderId, resourceId);
        assertThat(creatorOf("resource", resourceId)).isEqualTo(BOB_ID);

        // When
        jdbcTemplate.update("DELETE FROM reference_data.group_users WHERE user_id = ?", BOB_ID);

        // Then: having created them grants nothing, it is only kept for traceability
        assertCannotRead(bob(), folderId, resourceId);
        assertCannotWrite(bob(), folderId, resourceId);
        assertThat(creatorOf("resource", resourceId)).isEqualTo(BOB_ID);
    }

    @Test
    @DisplayName("findAllChildren : Only readable children are listed")
    void children_shouldOnlyListTheReadableOnes() throws Exception {
        // Given: a subfolder restricted to a group bob is not in
        joinGroup(TEAM_GROUP_ID, BOB_ID, true, false);
        String folderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);
        String sharedId = createFolder(alice(), "shared", "/docs");
        String restrictedId = createFolder(alice(), "restricted", "/docs", ROOT_GROUP_ID);

        // Pre-Checks: alice, who is in both groups, sees the two of them
        mockMvc.perform(get(FOLDERS_PATH + "/" + folderId + "/children").with(alice()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(sharedId)))
                .andExpect(jsonPath("$[*].id", hasItem(restrictedId)));

        // When & Then
        mockMvc.perform(get(FOLDERS_PATH + "/" + folderId + "/children").with(bob()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(sharedId)))
                .andExpect(jsonPath("$[*].id", not(hasItem(restrictedId))));
    }

    @Test
    @DisplayName("Unwritable group cannot be attached")
    void groups_shouldNotBeAttached_withoutWriteAccessToThem() throws Exception {
        // Given: bob may write in the folder, but not on the root group
        joinGroup(TEAM_GROUP_ID, BOB_ID, true, true);
        String folderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);

        // Pre-Checks
        assertThat(groupsOf(folderId)).containsExactly(TEAM_GROUP_ID);

        // When & Then
        assertRejected(requestFolder(bob(), "drafts", "/docs", TEAM_GROUP_ID, ROOT_GROUP_ID), "FOLDER_GROUP_ACCESS_DENIED");
        assertRejected(updateFolder(bob(), folderId, "docs", "/", TEAM_GROUP_ID, ROOT_GROUP_ID), "FOLDER_GROUP_ACCESS_DENIED");
        assertThat(groupsOf(folderId)).containsExactly(TEAM_GROUP_ID);
    }

    @Test
    @DisplayName("update : Shared folder cannot lose every group")
    void update_shouldBeRejected_whenItWouldRemoveEveryGroup() throws Exception {
        // Given
        String folderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);
        openPersonalFolder(alice());
        String personalPath = Folder.personalPathOf(ALICE_ID);
        String personalId = createFolder(alice(), "notes", personalPath);

        // Pre-Checks
        assertThat(groupsOf(folderId)).containsExactly(TEAM_GROUP_ID);
        assertThat(groupsOf(personalId)).isEmpty();

        // When & Then
        assertRejected(updateFolder(alice(), folderId, "renamed", "/"), "FOLDER_GROUP_REQUIRED");
        assertThat(completePathOf(folderId)).isEqualTo("/docs");
        assertThat(groupsOf(folderId)).containsExactly(TEAM_GROUP_ID);

        // And omitting the groups keeps them, while a personal folder still accepts an empty list
        mockMvc.perform(json(put(FOLDERS_PATH + "/" + folderId), new FolderRequest("renamed", "/", null)).with(alice()))
                .andExpect(status().isOk());
        assertThat(completePathOf(folderId)).isEqualTo("/renamed");
        assertThat(groupsOf(folderId)).containsExactly(TEAM_GROUP_ID);
        updateFolder(alice(), personalId, "diary", personalPath).andExpect(status().isOk());
        assertThat(completePathOf(personalId)).isEqualTo(personalPath + "/diary");
    }

    /**
     * Creates a resource through a request that also names a group, the way the removed resource permissions did.
     * The field is unknown to {@code CreateResourceRequest} and dropped by lenient deserialization, hence the 201;
     * what the caller above checks is that naming a group there widens nobody's access.
     */
    private String createResourceNamingTheTeamGroup(RequestPostProcessor user, String name, String folderId) throws Exception {
        String payload = """
                {"name": "%s", "content": "Content of %s", "source_type": "TEXT", "folder_id": %s,
                 "group_permissions": [{"group_id": "%s", "permission_id": "00000000-0000-0000-0000-0000000000ff"}]}
                """.formatted(name, name, folderId == null ? "null" : "\"" + folderId + "\"", TEAM_GROUP_ID);
        return idOf(mockMvc.perform(json(post(RESOURCES_PATH), payload).with(user)).andExpect(status().isCreated()));
    }

    private List<String> foldersSharedWith(UUID groupId) {
        return jdbcTemplate.queryForList(
                "SELECT folder_id::text FROM knowledge.folder_group WHERE group_id = ?", String.class, groupId);
    }

    private UUID groupIdNamed(String name) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM reference_data.groups WHERE name = ?", UUID.class, name);
    }
}
