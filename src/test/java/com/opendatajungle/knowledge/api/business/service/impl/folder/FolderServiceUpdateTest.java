package com.opendatajungle.knowledge.api.business.service.impl.folder;

import com.opendatajungle.commons.business.exception.NotFoundException;
import com.opendatajungle.commons.business.exception.ParamException;
import com.opendatajungle.knowledge.api.business.model.Folder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FolderServiceUpdateTest extends FolderServiceTestBase {
    @Test
    @DisplayName("update : Update applies name, path, groups and parent")
    void update_shouldPersistNewGroupIdsAndRecalculatedParentId() {
        // Given
        UUID id = UUID.randomUUID();
        UUID newGroupId = UUID.randomUUID();
        UUID newParentId = UUID.randomUUID();
        Folder request = new Folder(id, "renamed", "/new-parent", List.of(newGroupId), null);

        Folder existing = new Folder(id, "old-name", "/old-parent", List.of(UUID.randomUUID()), ALICE_ID);

        when(folderRepository.hasCurrentUserWriteAccess(id)).thenReturn(true);
        when(referenceDataUseCase.hasCurrentUserWriteGroupAccess(List.of(newGroupId))).thenReturn(true);
        when(folderRepository.findById(id)).thenReturn(Optional.of(existing));
        when(folderRepository.findFolderIdByCompletePath("/new-parent")).thenReturn(Optional.of(newParentId));
        when(folderRepository.hasCurrentUserWriteAccess(newParentId)).thenReturn(true);
        when(folderRepository.existsByCompletePath("/new-parent/renamed")).thenReturn(false);
        when(folderRepository.saveWithDescendants(existing, List.of())).thenReturn(existing);

        // When
        Folder result = service.update(request);

        // Then
        assertThat(result.getParentId()).isEqualTo(newParentId);
        assertThat(result.getGroupIds()).containsExactly(newGroupId);
        assertThat(result.getName()).isEqualTo("renamed");
        assertThat(result.getPath()).isEqualTo("/new-parent");
    }

    @Test
    @DisplayName("update : Unchanged path skips the existence check")
    void update_shouldSkipPathExistsCheck_whenCompletePathUnchanged() {
        // Given
        UUID id = UUID.randomUUID();
        Folder request = new Folder(id, "docs", "/root", null, null);

        Folder existing = new Folder(id, "docs", "/root", List.of(UUID.randomUUID()), ALICE_ID);

        when(folderRepository.hasCurrentUserWriteAccess(id)).thenReturn(true);
        when(folderRepository.findById(id)).thenReturn(Optional.of(existing));
        when(folderRepository.saveWithDescendants(existing, List.of())).thenReturn(existing);

        // When
        Folder result = service.update(request);

        // Then
        assertThat(result.getName()).isEqualTo("docs");
        verify(folderRepository, never()).existsByCompletePath(anyString());
    }

    @Test
    @DisplayName("update : Adding an unwritable group is rejected")
    void update_shouldThrowParamException_whenAddingGroupWithoutWriteAccess() {
        // Given
        UUID id = UUID.randomUUID();
        UUID newGroupId = UUID.randomUUID();
        Folder request = new Folder(id, "renamed", "/root", List.of(newGroupId), null);

        Folder existing = new Folder(id, "old-name", "/root", List.of(), ALICE_ID);

        when(folderRepository.hasCurrentUserWriteAccess(id)).thenReturn(true);
        when(folderRepository.findById(id)).thenReturn(Optional.of(existing));
        when(referenceDataUseCase.hasCurrentUserWriteGroupAccess(List.of(newGroupId))).thenReturn(false);

        // When & Then
        assertThatThrownBy(() -> service.update(request))
                .isInstanceOf(ParamException.class)
                .satisfies(ex -> assertThat(((ParamException) ex).getCode()).isEqualTo("FOLDER_GROUP_ACCESS_DENIED"));
    }

    @Test
    @DisplayName("update : Inheriting an unwritable group is rejected")
    void update_shouldThrowParamException_whenInheritingAParentGroupWithoutWriteAccess() {
        // Given
        UUID id = UUID.randomUUID();
        UUID parentGroupId = UUID.randomUUID();
        Folder request = new Folder(id, "renamed", "/root", null, null);

        Folder existing = new Folder(id, "old-name", "/root", List.of(), ALICE_ID);

        when(folderRepository.hasCurrentUserWriteAccess(id)).thenReturn(true);
        when(folderRepository.findById(id)).thenReturn(Optional.of(existing));
        when(folderRepository.getFolderGroupsIdByCompletePath("/root")).thenReturn(List.of(parentGroupId));
        when(referenceDataUseCase.hasCurrentUserWriteGroupAccess(List.of(parentGroupId))).thenReturn(false);

        // When & Then
        assertThatThrownBy(() -> service.update(request))
                .isInstanceOf(ParamException.class)
                .satisfies(ex -> assertThat(((ParamException) ex).getCode()).isEqualTo("FOLDER_GROUP_ACCESS_DENIED"));
    }

    @Test
    @DisplayName("update : Removing a group needs no write access on it")
    void update_shouldAllowRemovingGroup_withoutWriteAccessToIt() {
        // Given
        UUID id = UUID.randomUUID();
        UUID keptGroupId = UUID.randomUUID();
        UUID removedGroupId = UUID.randomUUID();
        Folder request = new Folder(id, "renamed", "/root", List.of(keptGroupId), null);

        Folder existing = new Folder(id, "old-name", "/root", List.of(keptGroupId, removedGroupId), ALICE_ID);

        when(folderRepository.hasCurrentUserWriteAccess(id)).thenReturn(true);
        when(folderRepository.findById(id)).thenReturn(Optional.of(existing));
        when(folderRepository.saveWithDescendants(existing, List.of())).thenReturn(existing);

        // When
        Folder result = service.update(request);

        // Then
        assertThat(result.getGroupIds()).containsExactly(keptGroupId);
    }

    @Test
    @DisplayName("update : Removing every group of a shared folder is rejected")
    void update_shouldThrowParamException_whenEveryGroupIsRemoved() {
        // Given
        UUID groupId = UUID.randomUUID();
        Folder folder = givenWritableFolder(new Folder(UUID.randomUUID(), "docs", "/team", List.of(groupId), ALICE_ID));

        // When & Then
        assertUpdateIsRejected(updateRequest(folder, "docs", "/team", List.of()), "FOLDER_GROUP_REQUIRED");
        assertThat(folder.getGroupIds()).containsExactly(groupId);
    }

    @Test
    @DisplayName("update : Folder of a personal space accepts an empty group list")
    void update_shouldAcceptAnEmptyGroupList_inAPersonalSpace() {
        // Given
        String personalPath = Folder.personalPathOf(ALICE_ID);
        Folder folder = givenWritableFolder(new Folder(UUID.randomUUID(), "notes", personalPath, List.of(), ALICE_ID));

        // When
        service.update(updateRequest(folder, "renamed", personalPath, List.of()));

        // Then
        verify(folderRepository).saveWithDescendants(folder, List.of());
        assertThat(folder.getCompletePath()).isEqualTo(personalPath + "/renamed");
    }

    @Test
    @DisplayName("update : Keeping a group needs no write access on it")
    void update_shouldAllowKeepingGroup_withoutWriteAccessToIt() {
        // Given
        UUID id = UUID.randomUUID();
        UUID existingGroupId = UUID.randomUUID();
        Folder request = new Folder(id, "renamed", "/root", List.of(existingGroupId), null);

        Folder existing = new Folder(id, "old-name", "/root", List.of(existingGroupId), ALICE_ID);

        when(folderRepository.hasCurrentUserWriteAccess(id)).thenReturn(true);
        when(folderRepository.findById(id)).thenReturn(Optional.of(existing));
        when(folderRepository.saveWithDescendants(existing, List.of())).thenReturn(existing);

        // When
        Folder result = service.update(request);

        // Then
        assertThat(result.getGroupIds()).containsExactly(existingGroupId);
    }

    @Test
    @DisplayName("update : Unknown new parent is not found")
    void update_shouldReportTheNewParentAsNotFound_whenItDoesNotExist() {
        // Given
        UUID id = UUID.randomUUID();
        Folder request = new Folder(id, "renamed", "/unknown", null, null);

        Folder existing = new Folder(id, "old-name", "/old-parent", List.of(), ALICE_ID);

        when(folderRepository.hasCurrentUserWriteAccess(id)).thenReturn(true);
        when(folderRepository.findById(id)).thenReturn(Optional.of(existing));
        when(folderRepository.findFolderIdByCompletePath("/unknown")).thenReturn(Optional.empty());

        // When & Then
        assertThatThrownBy(() -> service.update(request))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("update : Unwritable new parent is reported as not found")
    void update_shouldReportTheNewParentAsNotFound_whenTheCallerCannotWriteToIt() {
        // Given
        UUID id = UUID.randomUUID();
        UUID newParentId = UUID.randomUUID();
        Folder request = new Folder(id, "renamed", "/other-parent", null, null);

        Folder existing = new Folder(id, "old-name", "/old-parent", List.of(), ALICE_ID);

        when(folderRepository.hasCurrentUserWriteAccess(id)).thenReturn(true);
        when(folderRepository.findById(id)).thenReturn(Optional.of(existing));
        when(folderRepository.findFolderIdByCompletePath("/other-parent")).thenReturn(Optional.of(newParentId));
        when(folderRepository.hasCurrentUserWriteAccess(newParentId)).thenReturn(false);

        // When & Then: whether the target name is taken is not even looked up, so it cannot be disclosed
        assertThatThrownBy(() -> service.update(request))
                .isInstanceOf(NotFoundException.class);
        verify(folderRepository, never()).existsByCompletePath(any());
    }

    @Test
    @DisplayName("update : Update without write access is not found")
    void update_shouldThrowNotFoundException_whenNoWriteAccessToFolderItself() {
        // Given
        UUID id = UUID.randomUUID();
        Folder request = new Folder(id, "renamed", "/root", null, null);

        when(folderRepository.hasCurrentUserWriteAccess(id)).thenReturn(false);

        // When & Then
        assertThatThrownBy(() -> service.update(request))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("update : Update onto an existing path is rejected")
    void update_shouldThrowParamException_whenTargetPathAlreadyUsedByAnotherFolder() {
        // Given
        UUID id = UUID.randomUUID();
        Folder request = new Folder(id, "renamed", "/new-parent", null, null);

        Folder existing = new Folder(id, "old-name", "/old-parent", List.of(), ALICE_ID);

        when(folderRepository.hasCurrentUserWriteAccess(id)).thenReturn(true);
        when(folderRepository.findById(id)).thenReturn(Optional.of(existing));
        givenWritableParent("/new-parent");
        when(folderRepository.existsByCompletePath("/new-parent/renamed")).thenReturn(true);

        // When & Then
        assertThatThrownBy(() -> service.update(request))
                .isInstanceOf(ParamException.class)
                .satisfies(ex -> assertThat(((ParamException) ex).getCode()).isEqualTo("FOLDER_PATH_EXISTS"));
    }

    @Test
    @DisplayName("update : Updating a missing folder is not found")
    void update_shouldThrowNotFoundException_whenFolderDoesNotExist() {
        // Given
        UUID id = UUID.randomUUID();
        Folder request = new Folder(id, "renamed", "/root", null, null);

        when(folderRepository.hasCurrentUserWriteAccess(id)).thenReturn(true);
        when(folderRepository.findById(id)).thenReturn(Optional.empty());

        // When & Then
        assertThatThrownBy(() -> service.update(request))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("update : Move into the reserved namespace is rejected")
    void update_shouldThrowParamException_whenMovingAFolderIntoTheReservedNamespace() {
        // Given
        UUID id = UUID.randomUUID();
        Folder existing = new Folder(id, "docs", Folder.ROOT_PATH, List.of(), ALICE_ID);

        Folder request = new Folder(id, UUID.randomUUID().toString(), Folder.PERSONAL_FOLDERS_PATH, null, null);

        when(folderRepository.hasCurrentUserWriteAccess(id)).thenReturn(true);
        when(folderRepository.findById(id)).thenReturn(Optional.of(existing));

        // When & Then
        assertThatThrownBy(() -> service.update(request))
                .isInstanceOf(ParamException.class)
                .extracting(e -> ((ParamException) e).getCode())
                .isEqualTo("FOLDER_PATH_RESERVED");
        verify(folderRepository, never()).saveWithDescendants(any(), any());
    }

    @Test
    @DisplayName("update : Root cannot be renamed")
    void update_shouldThrowParamException_whenRenamingTheRoot() {
        // Given
        Folder root = givenWritableFolder(rootFolder());

        // When & Then
        assertUpdateIsRejected(updateRequest(root, "x", Folder.ROOT_PATH, null), "FOLDER_PATH_RESERVED");
    }

    @Test
    @DisplayName("update : Personal folder cannot leave its namespace")
    void update_shouldThrowParamException_whenMovingAPersonalFolder() {
        // Given: it would inherit the groups of the root and expose its private resources
        Folder personal = givenWritableFolder(
                new Folder(UUID.randomUUID(), ALICE_ID.toString(), Folder.PERSONAL_FOLDERS_PATH, List.of(), ALICE_ID));

        // When & Then
        assertUpdateIsRejected(updateRequest(personal, "x", Folder.ROOT_PATH, null), "FOLDER_PATH_RESERVED");
    }

    /**
     * A personal folder cannot be moved at all, not even deeper into the space it already owns.
     * The move is refused because the subject is a personal folder, whatever the destination.
     */
    @Test
    @DisplayName("update : Personal folder cannot be moved, even inside its own space")
    void update_shouldThrowParamException_whenAPersonalFolderIsMoved_evenIntoItsOwnSpace() {
        // Given
        Folder personal = givenWritableFolder(
                new Folder(UUID.randomUUID(), ALICE_ID.toString(), Folder.PERSONAL_FOLDERS_PATH, List.of(), ALICE_ID));

        // When & Then
        assertUpdateIsRejected(updateRequest(personal, "x", Folder.personalPathOf(ALICE_ID), null), "FOLDER_PATH_RESERVED");
    }

    @Test
    @DisplayName("update : Foreign folder cannot enter a personal space")
    void update_shouldThrowParamException_whenMovingSomeoneElsesFolderIntoAPersonalSpace() {
        // Given: neither the creator nor the owner of the space could reach it anymore
        Folder someoneElses = givenWritableFolder(
                new Folder(UUID.randomUUID(), "docs", "/team", List.of(UUID.randomUUID()), UUID.randomUUID()));

        // When & Then
        assertUpdateIsRejected(updateRequest(someoneElses, "docs", Folder.personalPathOf(ALICE_ID), null), "FOLDER_PATH_RESERVED");
    }

    @Test
    @DisplayName("update : Folder cannot be moved into its own subtree")
    void update_shouldThrowParamException_whenMovedUnderItselfOrOneOfItsDescendants() {
        // Given: a folder holding a child, so both destinations below exist under it
        Folder own = givenWritableFolder(
                new Folder(UUID.randomUUID(), "docs", "/team", List.of(UUID.randomUUID()), ALICE_ID));

        // Pre-Checks: the folder sits where the destinations are measured from
        assertThat(own.getCompletePath()).isEqualTo("/team/docs");

        // When & Then: under itself, then under one of its descendants
        assertUpdateIsRejected(updateRequest(own, "docs", "/team/docs", null), "FOLDER_PATH_INTO_ITSELF");
        assertUpdateIsRejected(updateRequest(own, "docs", "/team/docs/child", null), "FOLDER_PATH_INTO_ITSELF");
    }

    @Test
    @DisplayName("update : Folder cannot be moved into a personal space")
    void update_shouldThrowParamException_whenAFolderWouldEnterAPersonalSpace() {
        // Given: alice's own folder, and her own personal space as the destination
        Folder own = givenWritableFolder(new Folder(UUID.randomUUID(), "docs", "/team", List.of(UUID.randomUUID()), ALICE_ID));

        // Pre-Checks: the folder is shared, so the move would be what revokes its group
        assertThat(own.getGroupIds()).isNotEmpty();

        // When & Then
        assertUpdateIsRejected(updateRequest(own, "docs", Folder.personalPathOf(ALICE_ID), null), "FOLDER_PATH_RESERVED");
        assertThat(own.getCompletePath()).isEqualTo("/team/docs");
    }

    @Test
    @DisplayName("update : Move keeps the groups the folder already had")
    void update_shouldKeepItsOwnGroups_whenMoved() {
        // Given: none of the folder's groups is shared with the destination
        UUID ownGroupId = UUID.randomUUID();
        UUID otherOwnGroupId = UUID.randomUUID();
        Folder folder = givenWritableFolder(
                new Folder(UUID.randomUUID(), "docs", "/team", List.of(ownGroupId, otherOwnGroupId), ALICE_ID));
        givenWritableParent("/other");
        when(folderRepository.getFolderGroupsIdByCompletePath("/other")).thenReturn(List.of(UUID.randomUUID()));

        // When
        service.update(updateRequest(folder, "docs", "/other", null));

        // Then: the groups of the new parent gained nothing, and none of its own was dropped
        assertThat(folder.getGroupIds()).containsExactlyInAnyOrder(ownGroupId, otherOwnGroupId);
    }

    @Test
    @DisplayName("update : Move gives the parent groups to a folder that has none")
    void update_shouldTakeTheGroupsOfTheNewParent_whenItCarriesNone() {
        // Given: a folder with no group of its own, as a folder leaving a personal space has
        UUID parentGroupId = UUID.randomUUID();
        Folder folder = givenWritableFolder(new Folder(UUID.randomUUID(), "docs", "/team", List.of(), ALICE_ID));
        givenWritableParent("/other");
        when(folderRepository.getFolderGroupsIdByCompletePath("/other")).thenReturn(List.of(parentGroupId));
        when(referenceDataUseCase.hasCurrentUserWriteGroupAccess(List.of(parentGroupId))).thenReturn(true);

        // Pre-Checks: it is reachable by nobody before the move
        assertThat(folder.getGroupIds()).isEmpty();

        // When
        service.update(updateRequest(folder, "docs", "/other", null));

        // Then
        assertThat(folder.getGroupIds()).containsExactly(parentGroupId);
    }

    @Test
    @DisplayName("update : Rename relocates descendants")
    void update_shouldRelocateDescendants_whenRenamed() {
        // Given
        UUID groupId = UUID.randomUUID();
        UUID childGroupId = UUID.randomUUID();
        Folder folder = givenWritableFolder(new Folder(UUID.randomUUID(), "docs", "/team", List.of(groupId), ALICE_ID));
        Folder child = new Folder("child", "/team/docs", List.of(childGroupId), ALICE_ID);
        Folder grandchild = new Folder("grandchild", "/team/docs/child", List.of(childGroupId), ALICE_ID);
        when(folderRepository.findAllDescendants("/team/docs")).thenReturn(List.of(child, grandchild));

        // When
        service.update(updateRequest(folder, "renamed", "/team", List.of(groupId)));

        // Then
        verify(folderRepository).saveWithDescendants(folder, List.of(child, grandchild));
        assertThat(child.getCompletePath()).isEqualTo("/team/renamed/child");
        assertThat(grandchild.getCompletePath()).isEqualTo("/team/renamed/child/grandchild");
    }

    private static Folder updateRequest(Folder existing, String name, String path, List<UUID> groupIds) {
        return new Folder(existing.getId(), name, path, groupIds, null);
    }

    private void assertUpdateIsRejected(Folder request, String expectedCode) {
        assertThatThrownBy(() -> service.update(request))
                .isInstanceOf(ParamException.class)
                .extracting(e -> ((ParamException) e).getCode())
                .isEqualTo(expectedCode);
        verify(folderRepository, never()).saveWithDescendants(any(), any());
    }
}
