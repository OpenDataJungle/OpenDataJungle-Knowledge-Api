package com.opendatajungle.knowledge.api.business.service.impl;

import com.opendatajungle.commons.business.exception.AccessDeniedException;
import com.opendatajungle.commons.business.exception.NotFoundException;
import com.opendatajungle.commons.business.exception.ParamException;
import com.opendatajungle.knowledge.api.business.model.Folder;
import com.opendatajungle.knowledge.api.business.repository.FolderRepository;
import com.opendatajungle.knowledge.api.business.service.ReferenceDataUseCase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FolderServiceTest {
    private static final UUID ALICE_ID = UUID.fromString("a11ce000-0000-0000-0000-000000000001");
    private static final UUID PERSONAL_NAMESPACE_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Mock
    private FolderRepository folderRepository;

    @Mock
    private ReferenceDataUseCase referenceDataUseCase;

    @InjectMocks
    private FolderService service;

    @Test
    @DisplayName("create : Creation sets creator and parent")
    void create_shouldResolveAndSetParentId_whenParentExistsAndIsWritable() {
        // Given
        givenIdentity(ALICE_ID);
        Folder folder = new Folder("docs", "/root", List.of(), ALICE_ID);
        UUID parentId = UUID.randomUUID();
        when(folderRepository.findFolderIdByCompletePath("/root")).thenReturn(Optional.of(parentId));
        when(folderRepository.hasCurrentUserWriteAccess(parentId)).thenReturn(true);
        when(folderRepository.existsByCompletePath("/root/docs")).thenReturn(false);
        when(folderRepository.save(folder)).thenReturn(folder);

        // When
        service.create(folder);

        // Then
        assertThat(folder.getCreatedByUserId()).isEqualTo(ALICE_ID);
        assertThat(folder.getParentId()).isEqualTo(parentId);
    }

    @Test
    @DisplayName("create : Creation without groups inherits parent groups")
    void create_shouldFetchDefaultGroupIds_whenNoneProvided() {
        // Given
        givenIdentity(ALICE_ID);
        Folder folder = new Folder("docs", "/root", List.of(), ALICE_ID);
        UUID parentId = UUID.randomUUID();
        UUID defaultGroupId = UUID.randomUUID();
        when(folderRepository.findFolderIdByCompletePath("/root")).thenReturn(Optional.of(parentId));
        when(folderRepository.hasCurrentUserWriteAccess(parentId)).thenReturn(true);
        when(folderRepository.existsByCompletePath("/root/docs")).thenReturn(false);
        when(folderRepository.getFolderGroupsIdByCompletePath("/root")).thenReturn(List.of(defaultGroupId));
        when(folderRepository.save(folder)).thenReturn(folder);

        // When
        service.create(folder);

        // Then
        assertThat(folder.getGroupIds()).containsExactly(defaultGroupId);
    }

    @Test
    @DisplayName("create : Unwritable group is rejected")
    void create_shouldThrowParamException_whenGroupPermissionsNotWritable() {
        // Given
        UUID groupId = UUID.randomUUID();
        Folder folder = new Folder("docs", "/root", List.of(groupId), ALICE_ID);
        when(referenceDataUseCase.hasCurrentUserWriteGroupAccess(List.of(groupId))).thenReturn(false);

        // When & Then
        assertThatThrownBy(() -> service.create(folder))
                .isInstanceOf(ParamException.class)
                .satisfies(ex -> assertThat(((ParamException) ex).getCode()).isEqualTo("FOLDER_GROUP_ACCESS_DENIED"));
    }

    @Test
    @DisplayName("create : Writable group is kept")
    void create_shouldSucceed_whenGroupPermissionsAreWritable() {
        // Given
        givenIdentity(ALICE_ID);
        UUID groupId = UUID.randomUUID();
        UUID parentId = UUID.randomUUID();
        Folder folder = new Folder("docs", "/root", List.of(groupId), ALICE_ID);
        when(referenceDataUseCase.hasCurrentUserWriteGroupAccess(List.of(groupId))).thenReturn(true);
        when(folderRepository.findFolderIdByCompletePath("/root")).thenReturn(Optional.of(parentId));
        when(folderRepository.hasCurrentUserWriteAccess(parentId)).thenReturn(true);
        when(folderRepository.existsByCompletePath("/root/docs")).thenReturn(false);
        when(folderRepository.save(folder)).thenReturn(folder);

        // When
        Folder result = service.create(folder);

        // Then
        assertThat(result).isSameAs(folder);
        assertThat(folder.getGroupIds()).containsExactly(groupId);
    }

    @Test
    @DisplayName("create : Parent group needs no write access")
    void create_shouldAcceptAGroupOfTheParent_withoutWriteAccessToIt() {
        // Given
        UUID parentGroupId = UUID.randomUUID();
        UUID writableGroupId = UUID.randomUUID();
        Folder folder = new Folder("docs", "/root", List.of(parentGroupId, writableGroupId), null);
        givenIdentity(ALICE_ID);
        givenWritableParent("/root");
        when(folderRepository.getFolderGroupsIdByCompletePath("/root")).thenReturn(List.of(parentGroupId, UUID.randomUUID()));
        when(referenceDataUseCase.hasCurrentUserWriteGroupAccess(List.of(writableGroupId))).thenReturn(true);

        // When
        service.create(folder);

        // Then: only the group missing from the parent is checked, and the requested groups are kept
        verify(folderRepository).save(folder);
        assertThat(folder.getGroupIds()).containsExactly(parentGroupId, writableGroupId);
    }

    @Test
    @DisplayName("create : Foreign unwritable group is rejected")
    void create_shouldThrowParamException_whenAGroupIsNeitherWritableNorOnTheParent() {
        // Given
        UUID parentGroupId = UUID.randomUUID();
        UUID foreignGroupId = UUID.randomUUID();
        Folder folder = new Folder("docs", "/root", List.of(parentGroupId, foreignGroupId), null);
        when(folderRepository.getFolderGroupsIdByCompletePath("/root")).thenReturn(List.of(parentGroupId));
        when(referenceDataUseCase.hasCurrentUserWriteGroupAccess(List.of(foreignGroupId))).thenReturn(false);

        // When & Then
        assertThatThrownBy(() -> service.create(folder))
                .isInstanceOf(ParamException.class)
                .extracting(e -> ((ParamException) e).getCode())
                .isEqualTo("FOLDER_GROUP_ACCESS_DENIED");
        verify(folderRepository, never()).save(any());
    }

    @Test
    @DisplayName("create : Unknown parent is not found")
    void create_shouldReportTheParentAsNotFound_whenItDoesNotExist() {
        // Given
        Folder folder = new Folder("docs", "/unknown", List.of(), ALICE_ID);
        when(folderRepository.findFolderIdByCompletePath("/unknown")).thenReturn(Optional.empty());

        // When & Then
        assertThatThrownBy(() -> service.create(folder))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("create : Unwritable parent is reported as not found")
    void create_shouldReportTheParentAsNotFound_whenTheCallerCannotWriteToIt() {
        // Given
        Folder folder = new Folder("docs", "/root", List.of(), ALICE_ID);
        UUID parentId = UUID.randomUUID();
        when(folderRepository.findFolderIdByCompletePath("/root")).thenReturn(Optional.of(parentId));
        when(folderRepository.hasCurrentUserWriteAccess(parentId)).thenReturn(false);

        // When & Then
        assertThatThrownBy(() -> service.create(folder))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("create : Creation on an existing path is rejected")
    void create_shouldThrowParamException_whenPathAlreadyExists() {
        // Given
        Folder folder = new Folder("docs", "/root", List.of(), ALICE_ID);
        UUID parentId = UUID.randomUUID();
        when(folderRepository.findFolderIdByCompletePath("/root")).thenReturn(Optional.of(parentId));
        when(folderRepository.hasCurrentUserWriteAccess(parentId)).thenReturn(true);
        when(folderRepository.existsByCompletePath("/root/docs")).thenReturn(true);

        // When & Then
        assertThatThrownBy(() -> service.create(folder))
                .isInstanceOf(ParamException.class)
                .satisfies(ex -> assertThat(((ParamException) ex).getCode()).isEqualTo("FOLDER_PATH_EXISTS"));
    }

    @Test
    @DisplayName("getById : Folder is returned by id")
    void getById_shouldReturnFolder_whenFound() {
        // Given
        UUID id = UUID.randomUUID();
        Folder folder = new Folder(id, "docs", "/root", List.of(), ALICE_ID);
        when(folderRepository.findByIdWithAccessControl(id)).thenReturn(Optional.of(folder));

        // When
        Folder result = service.getById(id);

        // Then
        assertThat(result).isSameAs(folder);
    }

    @Test
    void getById_shouldThrowNotFoundException_whenMissing() {
        // Given
        UUID id = UUID.randomUUID();
        when(folderRepository.findByIdWithAccessControl(id)).thenReturn(Optional.empty());

        // When & Then
        assertThatThrownBy(() -> service.getById(id))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("listAll : Listing returns the accessible folders")
    void listAll_shouldDelegateToRepository() {
        // Given
        Folder folder = new Folder("docs", "/root", List.of(), ALICE_ID);
        when(folderRepository.findAllWithAccessControl()).thenReturn(List.of(folder));

        // When
        List<Folder> result = service.listAll();

        // Then
        assertThat(result).containsExactly(folder);
    }

    @Test
    @DisplayName("findAllChildren : Children of a folder are returned")
    void findAllChildren_shouldReturnChildren_whenParentExists() {
        // Given
        UUID parentId = UUID.randomUUID();
        Folder parent = new Folder("docs", "/root", List.of(), ALICE_ID);
        Folder child = new Folder("sub", "/root/docs", List.of(), ALICE_ID);
        when(folderRepository.findByIdWithAccessControl(parentId)).thenReturn(Optional.of(parent));
        when(folderRepository.findAllChildrenWithAccessControl(parentId)).thenReturn(List.of(child));

        // When
        List<Folder> result = service.findAllChildren(parentId);

        // Then
        assertThat(result).containsExactly(child);
    }

    @Test
    void findAllChildren_shouldThrowNotFoundException_whenParentMissing() {
        // Given
        UUID parentId = UUID.randomUUID();
        when(folderRepository.findByIdWithAccessControl(parentId)).thenReturn(Optional.empty());

        // When & Then
        assertThatThrownBy(() -> service.findAllChildren(parentId))
                .isInstanceOf(NotFoundException.class);
    }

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

        Folder existing = new Folder(id, "docs", "/root", List.of(), ALICE_ID);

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
        UUID existingGroupId = UUID.randomUUID();
        Folder request = new Folder(id, "renamed", "/root", List.of(), null);

        Folder existing = new Folder(id, "old-name", "/root", List.of(existingGroupId), ALICE_ID);

        when(folderRepository.hasCurrentUserWriteAccess(id)).thenReturn(true);
        when(folderRepository.findById(id)).thenReturn(Optional.of(existing));
        when(folderRepository.getFolderGroupsIdByCompletePath("/root")).thenReturn(List.of());
        when(folderRepository.saveWithDescendants(existing, List.of())).thenReturn(existing);

        // When
        Folder result = service.update(request);

        // Then
        assertThat(result.getGroupIds()).isEmpty();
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
    void update_shouldThrowParamException_whenNewParentPathDoesNotExist() {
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

        // When & Then
        assertThatThrownBy(() -> service.update(request))
                .isInstanceOf(NotFoundException.class);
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
    @DisplayName("delete : Writable folder is deleted")
    void delete_shouldDeleteFolder_whenCurrentUserHasWriteAccess() {
        // Given
        UUID id = UUID.randomUUID();
        Folder existing = new Folder(id, "docs", "/", List.of(), ALICE_ID);
        when(folderRepository.hasCurrentUserWriteAccess(id)).thenReturn(true);
        when(folderRepository.findById(id)).thenReturn(Optional.of(existing));

        // When
        service.delete(id);

        // Then
        verify(folderRepository).deleteById(id);
    }

    @Test
    @DisplayName("delete : Root cannot be deleted")
    void delete_shouldThrowParamException_whenFolderIsTheRoot() {
        // Given: every folder descends from the root, and parent_id cascades on delete
        Folder root = rootFolder();
        UUID id = root.getId();
        when(folderRepository.hasCurrentUserWriteAccess(id)).thenReturn(true);
        when(folderRepository.findById(id)).thenReturn(Optional.of(root));

        // When & Then
        assertThatThrownBy(() -> service.delete(id))
                .isInstanceOf(ParamException.class)
                .extracting(e -> ((ParamException) e).getCode())
                .isEqualTo("FOLDER_PATH_RESERVED");
        verify(folderRepository, never()).deleteById(any());
    }

    @Test
    @DisplayName("delete : Personal folder cannot be deleted")
    void delete_shouldThrowParamException_whenFolderIsAPersonalFolder() {
        // Given: deleting it would cascade through every resource created without an explicit folder
        UUID id = UUID.randomUUID();
        Folder personal = new Folder(id, ALICE_ID.toString(), Folder.PERSONAL_FOLDERS_PATH, List.of(), ALICE_ID);
        when(folderRepository.hasCurrentUserWriteAccess(id)).thenReturn(true);
        when(folderRepository.findById(id)).thenReturn(Optional.of(personal));

        // When & Then
        assertThatThrownBy(() -> service.delete(id))
                .isInstanceOf(ParamException.class)
                .extracting(e -> ((ParamException) e).getCode())
                .isEqualTo("FOLDER_PATH_RESERVED");
        verify(folderRepository, never()).deleteById(any());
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
     * <p>
     * This does not cover the generic "a folder cannot be moved under itself" rule, which production does not
     * implement yet (see the TODO in FolderService.update): here the move is refused because the subject is a
     * personal folder, whatever the destination.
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

    private static Folder rootFolder() {
        return new Folder(UUID.randomUUID(), "", Folder.ROOT_PATH, null, List.of(), ALICE_ID, null, null);
    }

    private Folder givenWritableFolder(Folder folder) {
        when(folderRepository.hasCurrentUserWriteAccess(folder.getId())).thenReturn(true);
        when(folderRepository.findById(folder.getId())).thenReturn(Optional.of(folder));
        return folder;
    }

    private void givenWritableParent(String completePath) {
        UUID parentId = UUID.randomUUID();
        when(folderRepository.findFolderIdByCompletePath(completePath)).thenReturn(Optional.of(parentId));
        when(folderRepository.hasCurrentUserWriteAccess(parentId)).thenReturn(true);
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

    @Test
    void delete_shouldThrowNotFoundException_whenNoWriteAccess() {
        // Given
        UUID id = UUID.randomUUID();
        when(folderRepository.hasCurrentUserWriteAccess(id)).thenReturn(false);

        // When & Then
        assertThatThrownBy(() -> service.delete(id))
                .isInstanceOf(NotFoundException.class);
        verify(folderRepository, never()).deleteById(any());
    }

    @Test
    @DisplayName("getOrCreateDefaultFolder : Existing personal folder is reused")
    void getOrCreateDefaultFolder_shouldReturnExistingFolder_whenAlreadyExists() {
        // Given
        Folder existing = new Folder(ALICE_ID.toString(), "/Users", List.of(), ALICE_ID);
        givenIdentity(ALICE_ID);
        when(folderRepository.findByCompletePath("/Users/" + ALICE_ID)).thenReturn(Optional.of(existing));

        // When
        Folder result = service.getOrCreateDefaultFolder();

        // Then
        assertThat(result).isSameAs(existing);
        verify(folderRepository, never()).save(any());
    }

    @Test
    @DisplayName("getOrCreateDefaultFolder : Missing personal folder is created")
    void getOrCreateDefaultFolder_shouldCreateFolder_whenNotExists() {
        // Given
        givenIdentity(ALICE_ID);
        givenPersonalFoldersNamespace();
        when(folderRepository.findByCompletePath(anyString())).thenReturn(Optional.empty());
        ArgumentCaptor<Folder> folderCaptor = ArgumentCaptor.forClass(Folder.class);
        Folder saved = new Folder(ALICE_ID.toString(), "/Users", List.of(), ALICE_ID);
        when(folderRepository.save(folderCaptor.capture())).thenReturn(saved);

        // When
        Folder result = service.getOrCreateDefaultFolder();

        // Then
        assertThat(result).isSameAs(saved);
        Folder captured = folderCaptor.getValue();
        assertThat(captured.getName()).isEqualTo(ALICE_ID.toString());
        assertThat(captured.getPath()).isEqualTo("/Users");
        assertThat(captured.getParentId()).isEqualTo(PERSONAL_NAMESPACE_ID);
        assertThat(captured.getCreatedByUserId()).isEqualTo(ALICE_ID);
        assertThat(captured.getCompletePath()).isEqualTo("/Users/" + ALICE_ID);
    }

    @Test
    @DisplayName("getOrCreateDefaultFolder : Missing personal namespace fails creation")
    void getOrCreateDefaultFolder_shouldThrowIllegalState_whenTheNamespaceIsMissing() {
        // Given: the namespace is seeded with the schema, so its absence is a broken installation
        givenIdentity(ALICE_ID);
        when(folderRepository.findByCompletePath(anyString())).thenReturn(Optional.empty());
        when(folderRepository.findFolderIdByCompletePath(Folder.PERSONAL_FOLDERS_PATH)).thenReturn(Optional.empty());

        // When & Then
        assertThatThrownBy(() -> service.getOrCreateDefaultFolder())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(Folder.PERSONAL_FOLDERS_PATH);
        verify(folderRepository, never()).save(any());
    }

    @Test
    @DisplayName("create : Personal folder cannot be created directly")
    void create_shouldThrowParamException_whenCreatingAPersonalFolderDirectly() {
        // Given
        Folder folder = new Folder(UUID.randomUUID().toString(), Folder.PERSONAL_FOLDERS_PATH, List.of(), null);

        // When & Then: only getOrCreateDefaultFolder may write in that namespace
        assertThatThrownBy(() -> service.create(folder))
                .isInstanceOf(ParamException.class)
                .extracting(e -> ((ParamException) e).getCode())
                .isEqualTo("FOLDER_PATH_RESERVED");
        verify(folderRepository, never()).save(any());
    }

    @Test
    @DisplayName("create : The personal namespace itself cannot be created")
    void create_shouldThrowParamException_whenCreatingTheNamespaceItself() {
        // Given
        Folder folder = new Folder("Users", Folder.ROOT_PATH, List.of(), ALICE_ID);

        // When & Then
        assertThatThrownBy(() -> service.create(folder))
                .isInstanceOf(ParamException.class)
                .extracting(e -> ((ParamException) e).getCode())
                .isEqualTo("FOLDER_PATH_RESERVED");
        verify(folderRepository, never()).save(any());
    }

    /**
     * A storage failure reaches the caller instead of being swallowed into a folder that was never stored.
     */
    @Test
    @DisplayName("getOrCreateDefaultFolder : Storage failure is not swallowed")
    void getOrCreateDefaultFolder_shouldPropagate_whenSaveFails() {
        // Given
        givenIdentity(ALICE_ID);
        givenPersonalFoldersNamespace();
        when(folderRepository.findByCompletePath(Folder.personalPathOf(ALICE_ID))).thenReturn(Optional.empty());
        when(folderRepository.save(any(Folder.class))).thenThrow(new IllegalStateException("disk on fire"));

        // When & Then
        assertThatThrownBy(() -> service.getOrCreateDefaultFolder())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("disk on fire");
        verify(folderRepository, times(1)).save(any(Folder.class));
    }

    @Test
    @DisplayName("getOrCreateDefaultFolder : Unresolved identity creates no folder")
    void getOrCreateDefaultFolder_shouldThrowAccessDenied_whenIdentityCannotBeResolved() {
        // Given
        when(referenceDataUseCase.getCurrentUserId())
                .thenThrow(new AccessDeniedException("Could not resolve the current user"));

        // When & Then
        assertThatThrownBy(() -> service.getOrCreateDefaultFolder()).isInstanceOf(AccessDeniedException.class);
        verify(folderRepository, never()).save(any());
    }

    private void givenIdentity(UUID userId) {
        lenient().when(referenceDataUseCase.getCurrentUserId()).thenReturn(userId);
    }

    private void givenPersonalFoldersNamespace() {
        lenient().when(folderRepository.findFolderIdByCompletePath(Folder.PERSONAL_FOLDERS_PATH))
                .thenReturn(Optional.of(PERSONAL_NAMESPACE_ID));
    }

    @Test
    void hasCurrentUserWriteAccess_shouldDelegateToRepository() {
        // Given
        UUID id = UUID.randomUUID();
        when(folderRepository.hasCurrentUserWriteAccess(id)).thenReturn(true);

        // When
        boolean result = service.hasCurrentUserWriteAccess(id);

        // Then
        assertThat(result).isTrue();
    }
}
