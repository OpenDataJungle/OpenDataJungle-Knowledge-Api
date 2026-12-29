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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FolderServiceCreateTest extends FolderServiceTestBase {
    @Test
    @DisplayName("create : Creation sets creator and parent")
    void create_shouldResolveAndSetParentId_whenParentExistsAndIsWritable() {
        // Given
        givenIdentity(ALICE_ID);
        Folder folder = new Folder("docs", "/root", List.of(), null);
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
        givenWritableParent("/root");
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
        givenWritableParent("/root");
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

        // When & Then: the groups of the parent are not even read
        assertThatThrownBy(() -> service.create(folder))
                .isInstanceOf(NotFoundException.class);
        verify(folderRepository, never()).getFolderGroupsIdByCompletePath(any());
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
}
