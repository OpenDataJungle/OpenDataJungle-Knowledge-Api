package com.opendatajungle.knowledge.api.security;

import com.opendatajungle.knowledge.api.business.model.Folder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PersonalSpaceIT extends AccessControlTestBase {
    private static final String PERSONAL_NAMESPACE_FOLDER_ID = "00000000-0000-0000-0000-000000000002";

    /**
     * A personal space is keyed by the user id, so renaming the user at the identity provider does not move it.
     */
    @Test
    @DisplayName("getMyDefaultFolder : Personal folder is keyed by user id, not username")
    void personalFolder_shouldFollowTheUserId_whenTheUsernameChanges() throws Exception {
        // Given
        String folderId = openPersonalFolder(alice());

        // Pre-Checks
        assertThat(completePathOf(folderId)).isEqualTo(Folder.personalPathOf(ALICE_ID));

        // When: alice is renamed at the identity provider
        doReturn(ALICE_ID).when(referenceDataRepository).getCurrentUserId();

        // Then: the same folder answers, and its path never carried the username in the first place
        assertThat(openPersonalFolder(user("alice-renamed", ALL_SCOPES))).isEqualTo(folderId);
        assertThat(completePathOf(folderId))
                .isEqualTo(Folder.personalPathOf(ALICE_ID))
                .doesNotContain("alice");
    }

    @Test
    @DisplayName("Personal space is private to its owner")
    void personalSpace_shouldBeReachableByItsOwnerOnly() throws Exception {
        // Given: a subfolder and a resource, none of which carries a group
        openPersonalFolder(alice());
        String folderId = createFolder(alice(), "notes", Folder.personalPathOf(ALICE_ID));
        String resourceId = createResource(alice(), "diary", folderId);

        // Pre-Checks
        assertThat(groupsOf(folderId)).isEmpty();

        // When & Then
        assertCanRead(alice(), folderId, resourceId);
        assertCannotRead(bob(), folderId, resourceId);
        assertCannotWrite(bob(), folderId, resourceId);
        mockMvc.perform(delete(FOLDERS_PATH + "/" + folderId).with(alice())).andExpect(status().isOk());
    }

    /**
     * A resource created without a folder lands in its creator's personal space, and is reachable by nobody else.
     */
    @Test
    @DisplayName("Folderless resource lands in the personal space")
    void personalSpace_shouldHoldTheResourcesCreatedWithoutFolder() throws Exception {
        // Given
        String resourceId = createResource(alice(), "diary", null);
        String folderId = openPersonalFolder(alice());

        // Then: the personal folder is where the resource actually sits, not merely where it can be read from
        assertThat(resourceNamesIn(folderId)).contains("diary");

        // When & Then
        assertCanRead(alice(), folderId, resourceId);
        assertCannotRead(bob(), folderId, resourceId);
        assertCannotWrite(bob(), folderId, resourceId);
    }

    @Test
    @DisplayName("create : Reserved personal paths cannot be claimed")
    void personalSpace_shouldNotBeCreatedForSomeoneElse() throws Exception {
        // Given: alice may write under the root
        String bobPath = Folder.personalPathOf(BOB_ID);

        // Pre-Checks
        requestFolder(alice(), "docs", Folder.ROOT_PATH).andExpect(status().isCreated());

        // When & Then: neither the namespace, nor the folder of bob, nor a path forged through the name
        assertRejected(requestFolder(alice(), "Users", Folder.ROOT_PATH), "FOLDER_PATH_RESERVED");
        assertRejected(requestFolder(alice(), BOB_ID.toString(), Folder.PERSONAL_FOLDERS_PATH), "FOLDER_PATH_RESERVED");
        assertRejected(requestFolder(alice(), "Users/" + BOB_ID + "/notes", Folder.ROOT_PATH), "FOLDER_NAME_INVALID");

        // And bob still gets his own personal folder
        String bobFolderId = openPersonalFolder(bob());
        assertThat(completePathOf(bobFolderId)).isEqualTo(bobPath);
        assertThat(creatorOf("folder", bobFolderId)).isEqualTo(BOB_ID);
    }

    @Test
    @DisplayName("Personal space rejects groups")
    void personalSpace_shouldNotBeShared() throws Exception {
        // Given
        String personalFolderId = openPersonalFolder(alice());
        String personalPath = Folder.personalPathOf(ALICE_ID);

        // Pre-Checks: alice may use the group elsewhere
        requestFolder(alice(), "docs", Folder.ROOT_PATH, TEAM_GROUP_ID).andExpect(status().isCreated());

        // When & Then
        assertRejected(requestFolder(alice(), "notes", personalPath, TEAM_GROUP_ID), "FOLDER_GROUP_NOT_ALLOWED");
        assertRejected(updateFolder(alice(), personalFolderId, ALICE_ID.toString(), Folder.PERSONAL_FOLDERS_PATH, TEAM_GROUP_ID),
                "FOLDER_GROUP_NOT_ALLOWED");
        assertThat(childNamesOf(personalFolderId)).isEmpty();
        assertThat(groupsOf(personalFolderId)).isEmpty();
    }

    @Test
    @DisplayName("Personal folder cannot be moved or deleted")
    void personalFolder_shouldNotBeMovedNorDeleted() throws Exception {
        // Given
        String personalFolderId = openPersonalFolder(alice());

        // Pre-Checks
        assertThat(completePathOf(personalFolderId)).isEqualTo(Folder.personalPathOf(ALICE_ID));

        // When & Then
        assertRejected(updateFolder(alice(), personalFolderId, "public", Folder.ROOT_PATH), "FOLDER_PATH_RESERVED");
        assertRejected(mockMvc.perform(delete(FOLDERS_PATH + "/" + personalFolderId).with(alice())), "FOLDER_PATH_RESERVED");

        // And it is still there, untouched
        assertThat(completePathOf(personalFolderId)).isEqualTo(Folder.personalPathOf(ALICE_ID));
    }

    /**
     * The namespace holding the personal folders is reached by nobody, not even by the user who created it.
     */
    @Test
    @DisplayName("Personal namespace folder stays hidden")
    void personalFoldersNamespace_shouldBeReachableByNobody() throws Exception {
        // Given: a folder both callers read, next to the namespace, so no listing below is empty by accident
        joinGroup(TEAM_GROUP_ID, BOB_ID, true, false);
        String readableId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);

        // Pre-Checks: the namespace carries no group, and alice is the user it was created by
        assertThat(groupsOf(PERSONAL_NAMESPACE_FOLDER_ID)).isEmpty();
        assertThat(creatorOf("folder", PERSONAL_NAMESPACE_FOLDER_ID)).isEqualTo(ALICE_ID);

        // When & Then: neither its creator nor anybody else reaches it, directly or through a listing
        mockMvc.perform(get(FOLDERS_PATH + "/" + PERSONAL_NAMESPACE_FOLDER_ID).with(alice())).andExpect(status().isNotFound());
        mockMvc.perform(get(FOLDERS_PATH + "/" + PERSONAL_NAMESPACE_FOLDER_ID).with(bob())).andExpect(status().isNotFound());
        assertThat(idsIn(get(FOLDERS_PATH).with(alice()), "id"))
                .contains(readableId)
                .doesNotContain(PERSONAL_NAMESPACE_FOLDER_ID);
        assertThat(idsIn(get(FOLDERS_PATH).with(bob()), "id"))
                .contains(readableId)
                .doesNotContain(PERSONAL_NAMESPACE_FOLDER_ID);
        assertThat(idsIn(get(FOLDERS_PATH + "/" + ROOT_FOLDER_ID + "/children").with(alice()), "id"))
                .contains(readableId)
                .doesNotContain(PERSONAL_NAMESPACE_FOLDER_ID);
    }
}
