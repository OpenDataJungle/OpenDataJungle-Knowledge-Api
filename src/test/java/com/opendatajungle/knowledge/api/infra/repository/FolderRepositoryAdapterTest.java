package com.opendatajungle.knowledge.api.infra.repository;

import com.opendatajungle.commons.business.exception.AccessDeniedException;
import com.opendatajungle.commons.business.exception.NotFoundException;
import com.opendatajungle.knowledge.api.business.model.Folder;
import com.opendatajungle.knowledge.api.business.service.ReferenceDataUseCase;
import com.opendatajungle.knowledge.api.infra.entity.FolderEntity;
import com.opendatajungle.knowledge.api.infra.entity.GroupEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FolderRepositoryAdapterTest {
    private static final UUID ALICE_ID = UUID.randomUUID();
    private static final String ALICE_PERSONAL_FOLDER = Folder.personalPathOf(ALICE_ID);

    @Mock
    private FolderJpaRepository folderJpaRepository;

    @Mock
    private ReferenceDataUseCase referenceDataUseCase;

    @Mock
    private ReferenceDataRepository referenceDataRepository;

    @InjectMocks
    private FolderRepositoryAdapter adapter;

    private void givenCurrentUser() {
        lenient().when(referenceDataUseCase.getCurrentUserId()).thenReturn(ALICE_ID);
    }

    @Test
    @DisplayName("save : Saved folder keeps groups and creator")
    void save_shouldMapGroupIdsToGroupEntities() {
        // Given
        UUID groupId1 = UUID.randomUUID();
        UUID groupId2 = UUID.randomUUID();
        Folder folder = new Folder("docs", "/root", List.of(groupId1, groupId2), ALICE_ID);
        FolderEntity savedEntity = new FolderEntity();
        savedEntity.setPath("/root");
        savedEntity.setId(UUID.randomUUID());
        savedEntity.setName("docs");
        when(folderJpaRepository.saveAndFlush(any(FolderEntity.class))).thenReturn(savedEntity);

        ArgumentCaptor<FolderEntity> captor = ArgumentCaptor.forClass(FolderEntity.class);

        // When
        Folder result = adapter.save(folder);

        // Then
        assertThat(result.getId()).isEqualTo(savedEntity.getId());
        verify(folderJpaRepository).saveAndFlush(captor.capture());
        Set<UUID> capturedGroupIds = captor.getValue().getGroups().stream().map(GroupEntity::getId).collect(Collectors.toSet());
        assertThat(capturedGroupIds).containsExactlyInAnyOrder(groupId1, groupId2);
        assertThat(captor.getValue().getCreatedByUserId()).isEqualTo(ALICE_ID);
    }

    @Test
    @DisplayName("save : Folder without groups is saved with none")
    void save_shouldMapToEmptyGroupSet_whenGroupIdsIsNull() {
        // Given
        Folder folder = new Folder("docs", "/root", null, ALICE_ID);
        FolderEntity savedEntity = new FolderEntity();
        savedEntity.setName("docs");
        savedEntity.setPath("/root");
        when(folderJpaRepository.saveAndFlush(any(FolderEntity.class))).thenReturn(savedEntity);

        ArgumentCaptor<FolderEntity> captor = ArgumentCaptor.forClass(FolderEntity.class);

        // When
        adapter.save(folder);

        // Then
        verify(folderJpaRepository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getGroups()).isEmpty();
    }

    @Test
    @DisplayName("saveWithDescendants : Folder and descendants are all saved")
    void saveWithDescendants_shouldSaveEveryFolderAndReturnTheFirst() {
        // Given
        Folder folder = new Folder("docs", "/team", List.of(), ALICE_ID);
        Folder child = new Folder("child", "/team/docs", List.of(), ALICE_ID);
        when(folderJpaRepository.saveAndFlush(any(FolderEntity.class))).thenAnswer(call -> call.getArgument(0));
        ArgumentCaptor<FolderEntity> captor = ArgumentCaptor.forClass(FolderEntity.class);

        // When
        Folder result = adapter.saveWithDescendants(folder, List.of(child));

        // Then
        assertThat(result.getCompletePath()).isEqualTo("/team/docs");
        verify(folderJpaRepository, times(2)).saveAndFlush(captor.capture());
        assertThat(captor.getAllValues()).extracting(FolderEntity::getCompletePath)
                .containsExactly("/team/docs", "/team/docs/child");
    }

    @Test
    @DisplayName("findById : Folder is found by id")
    void findById_shouldReturnMappedFolder_whenPresent() {
        // Given
        UUID id = UUID.randomUUID();
        FolderEntity entity = new FolderEntity();
        entity.setPath("/root");
        entity.setId(id);
        entity.setName("docs");
        when(folderJpaRepository.findById(id)).thenReturn(Optional.of(entity));

        // When
        Optional<Folder> result = adapter.findById(id);

        // Then
        assertThat(result).isPresent();
        assertThat(result.get().getId()).isEqualTo(id);
    }

    @Test
    void findById_shouldReturnEmpty_whenAbsent() {
        // Given
        UUID id = UUID.randomUUID();
        when(folderJpaRepository.findById(id)).thenReturn(Optional.empty());

        // When
        Optional<Folder> result = adapter.findById(id);

        // Then
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("findByCompletePath : Folder found by path keeps its owner")
    void findByCompletePath_shouldReturnMappedFolderWithItsOwner() {
        // Given
        FolderEntity entity = new FolderEntity();
        entity.setName("docs");
        entity.setPath("/root");
        entity.setId(UUID.randomUUID());
        entity.setCreatedByUserId(ALICE_ID);
        when(folderJpaRepository.findByCompletePath("/root/docs")).thenReturn(Optional.of(entity));

        // When
        Optional<Folder> result = adapter.findByCompletePath("/root/docs");

        // Then
        assertThat(result).isPresent();
        assertThat(result.get().getId()).isEqualTo(entity.getId());
        assertThat(result.get().getCreatedByUserId()).isEqualTo(ALICE_ID);
    }

    @Test
    @DisplayName("findAllWithAccessControl : Unresolved caller reads no folder")
    void findAllWithAccessControl_shouldRefuseAndReadNothing_whenTheCallerIdentityCannotBeResolved() {
        // Given
        when(referenceDataUseCase.getCurrentUserId())
                .thenThrow(new AccessDeniedException("Could not resolve the current user"));

        // When & Then
        assertThatThrownBy(() -> adapter.findAllWithAccessControl()).isInstanceOf(AccessDeniedException.class);
        verify(folderJpaRepository, never()).findAllWithAccessControl(any(), any());
    }

    @Test
    @DisplayName("findByIdWithAccessControl : Lookup by id is scoped to the caller")
    void findByIdWithAccessControl_shouldQueryUsingCurrentUser() {
        // Given
        UUID id = UUID.randomUUID();
        FolderEntity entity = new FolderEntity();
        entity.setName("docs");
        entity.setPath("/root");
        entity.setId(id);
        givenCurrentUser();
        when(folderJpaRepository.findByIdWithAccessControl(id, ALICE_ID, ALICE_PERSONAL_FOLDER)).thenReturn(Optional.of(entity));

        // When
        Optional<Folder> result = adapter.findByIdWithAccessControl(id);

        // Then
        assertThat(result).isPresent();
    }

    @Test
    void existsById_shouldDelegate() {
        // Given
        UUID id = UUID.randomUUID();
        when(folderJpaRepository.existsById(id)).thenReturn(true);

        // When & Then
        assertThat(adapter.existsById(id)).isTrue();
    }

    @Test
    void existsByCompletePath_shouldDelegate() {
        // Given
        when(folderJpaRepository.existsByCompletePath("/root/docs")).thenReturn(true);

        // When & Then
        assertThat(adapter.existsByCompletePath("/root/docs")).isTrue();
    }

    @Test
    @DisplayName("findAllWithAccessControl : Accessible folders are mapped")
    void findAllWithAccessControl_shouldMapEntity() {
        // Given
        FolderEntity entity = new FolderEntity();
        entity.setName("docs");
        entity.setPath("/root");
        entity.setId(UUID.randomUUID());
        givenCurrentUser();
        when(folderJpaRepository.findAllWithAccessControl(ALICE_ID, ALICE_PERSONAL_FOLDER)).thenReturn(List.of(entity));

        // When
        List<Folder> result = adapter.findAllWithAccessControl();

        // Then
        assertThat(result).extracting(Folder::getId).containsExactly(entity.getId());
    }

    @Test
    @DisplayName("findAllChildrenWithAccessControl : Accessible children are mapped")
    void findAllChildrenWithAccessControl_shouldMapEntity() {
        // Given
        UUID parentId = UUID.randomUUID();
        FolderEntity child = new FolderEntity();
        child.setName("docs");
        child.setPath("/root");
        child.setId(UUID.randomUUID());
        givenCurrentUser();
        when(folderJpaRepository.findAllChildrenWithAccessControl(parentId, ALICE_ID, ALICE_PERSONAL_FOLDER)).thenReturn(List.of(child));

        // When
        List<Folder> result = adapter.findAllChildrenWithAccessControl(parentId);

        // Then
        assertThat(result).extracting(Folder::getId).containsExactly(child.getId());
    }

    @Test
    void deleteById_shouldDelegate() {
        // Given
        UUID id = UUID.randomUUID();

        // When
        adapter.deleteById(id);

        // Then
        verify(folderJpaRepository).deleteById(id);
    }

    @Test
    @DisplayName("hasCurrentUserWriteAccess : Owner can write own personal folder")
    void hasCurrentUserWriteAccess_shouldReturnTrue_whenFolderIsCallersPersonalFolder() {
        // Given: the personal folder carries no group, so its creator is the only way in
        UUID id = UUID.randomUUID();
        FolderEntity entity = new FolderEntity();
        entity.setId(id);
        entity.setCreatedByUserId(ALICE_ID);
        entity.setCompletePath(ALICE_PERSONAL_FOLDER);
        when(folderJpaRepository.findById(id)).thenReturn(Optional.of(entity));
        givenCurrentUser();

        // When & Then
        assertThat(adapter.hasCurrentUserWriteAccess(id)).isTrue();
    }

    @Test
    @DisplayName("hasCurrentUserWriteAccess : Owner can write inside personal space")
    void hasCurrentUserWriteAccess_shouldReturnTrue_whenFolderIsNestedInCallersPersonalSpace() {
        // Given: a subfolder of the personal folder, which inherits its parent's absence of group
        UUID id = UUID.randomUUID();
        FolderEntity entity = new FolderEntity();
        entity.setId(id);
        entity.setCreatedByUserId(ALICE_ID);
        entity.setCompletePath(ALICE_PERSONAL_FOLDER + "/sub");
        when(folderJpaRepository.findById(id)).thenReturn(Optional.of(entity));
        givenCurrentUser();

        // When & Then
        assertThat(adapter.hasCurrentUserWriteAccess(id)).isTrue();
    }

    @Test
    @DisplayName("hasCurrentUserWriteAccess : No write inside another personal space")
    void hasCurrentUserWriteAccess_shouldReturnFalse_whenFolderIsNestedInAnotherUsersPersonalSpace() {
        // Given
        UUID id = UUID.randomUUID();
        FolderEntity entity = new FolderEntity();
        entity.setId(id);
        entity.setCreatedByUserId(ALICE_ID);
        entity.setCompletePath(Folder.personalPathOf(UUID.randomUUID()) + "/sub");
        entity.setGroups(Set.of());
        when(folderJpaRepository.findById(id)).thenReturn(Optional.of(entity));
        givenCurrentUser();
        when(referenceDataRepository.getGroupWriteAccess()).thenReturn(List.of());

        // When & Then
        assertThat(adapter.hasCurrentUserWriteAccess(id)).isFalse();
    }

    @Test
    @DisplayName("hasCurrentUserWriteAccess : Creator of ordinary folder cannot write")
    void hasCurrentUserWriteAccess_shouldReturnFalse_whenCreatorOfAnOrdinaryFolderHasNoGroup() {
        // Given: outside the personal folder, having created the folder grants nothing
        UUID id = UUID.randomUUID();
        FolderEntity entity = new FolderEntity();
        entity.setId(id);
        entity.setCreatedByUserId(ALICE_ID);
        entity.setCompletePath("/shared");
        entity.setGroups(Set.of());
        when(folderJpaRepository.findById(id)).thenReturn(Optional.of(entity));
        givenCurrentUser();
        when(referenceDataRepository.getGroupWriteAccess()).thenReturn(List.of());

        // When & Then
        assertThat(adapter.hasCurrentUserWriteAccess(id)).isFalse();
    }

    @Test
    @DisplayName("hasCurrentUserWriteAccess : No write on another user's personal folder")
    void hasCurrentUserWriteAccess_shouldReturnFalse_whenPersonalFolderPathBelongsToAnotherUser() {
        // Given: a folder squatting another user's personal path must not grant access
        UUID id = UUID.randomUUID();
        FolderEntity entity = new FolderEntity();
        entity.setId(id);
        entity.setCreatedByUserId(ALICE_ID);
        entity.setCompletePath(Folder.personalPathOf(UUID.randomUUID()));
        entity.setGroups(Set.of());
        when(folderJpaRepository.findById(id)).thenReturn(Optional.of(entity));
        givenCurrentUser();
        when(referenceDataRepository.getGroupWriteAccess()).thenReturn(List.of());

        // When & Then
        assertThat(adapter.hasCurrentUserWriteAccess(id)).isFalse();
    }

    @Test
    @DisplayName("hasCurrentUserWriteAccess : Writable group grants folder write")
    void hasCurrentUserWriteAccess_shouldReturnTrue_whenUserGroupHasWriteAccess() {
        // Given
        UUID id = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        GroupEntity group = new GroupEntity();
        group.setId(groupId);
        FolderEntity entity = new FolderEntity();
        entity.setId(id);
        entity.setCreatedByUserId(UUID.randomUUID());
        entity.setGroups(Set.of(group));
        when(folderJpaRepository.findById(id)).thenReturn(Optional.of(entity));
        givenCurrentUser();
        when(referenceDataRepository.getGroupWriteAccess()).thenReturn(List.of(groupId));

        // When & Then
        assertThat(adapter.hasCurrentUserWriteAccess(id)).isTrue();
    }

    @Test
    @DisplayName("hasCurrentUserWriteAccess : No group grants no write")
    void hasCurrentUserWriteAccess_shouldReturnFalse_whenNoGroupGrantsAccess() {
        // Given
        UUID id = UUID.randomUUID();
        FolderEntity entity = new FolderEntity();
        entity.setId(id);
        entity.setCreatedByUserId(UUID.randomUUID());
        entity.setGroups(Set.of());
        when(folderJpaRepository.findById(id)).thenReturn(Optional.of(entity));
        givenCurrentUser();
        when(referenceDataRepository.getGroupWriteAccess()).thenReturn(List.of());

        // When & Then
        assertThat(adapter.hasCurrentUserWriteAccess(id)).isFalse();
    }

    @Test
    void hasCurrentUserWriteAccess_shouldThrowNotFoundException_whenFolderMissing() {
        // Given
        UUID id = UUID.randomUUID();
        when(folderJpaRepository.findById(id)).thenReturn(Optional.empty());

        // When & Then
        assertThatThrownBy(() -> adapter.hasCurrentUserWriteAccess(id))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void findFolderIdByCompletePath_shouldReturnId_whenFound() {
        // Given
        UUID id = UUID.randomUUID();
        FolderEntity entity = new FolderEntity();
        entity.setId(id);
        when(folderJpaRepository.findByCompletePath("/root")).thenReturn(Optional.of(entity));

        // When
        Optional<UUID> result = adapter.findFolderIdByCompletePath("/root");

        // Then
        assertThat(result).contains(id);
    }

    @Test
    void findFolderIdByCompletePath_shouldReturnEmpty_whenNotFound() {
        // Given
        when(folderJpaRepository.findByCompletePath("/unknown")).thenReturn(Optional.empty());

        // When
        Optional<UUID> result = adapter.findFolderIdByCompletePath("/unknown");

        // Then
        assertThat(result).isEmpty();
    }

    @Test
    void getFolderGroupsIdByCompletePath_shouldReturnGroupIds_whenFolderExists() {
        // Given
        UUID groupId = UUID.randomUUID();
        GroupEntity group = new GroupEntity();
        group.setId(groupId);
        FolderEntity entity = new FolderEntity();
        entity.setGroups(Set.of(group));
        when(folderJpaRepository.findByCompletePath("/root")).thenReturn(Optional.of(entity));

        // When
        List<UUID> result = adapter.getFolderGroupsIdByCompletePath("/root");

        // Then
        assertThat(result).containsExactly(groupId);
    }

    @Test
    void getFolderGroupsIdByCompletePath_shouldReturnEmptyList_whenFolderDoesNotExist() {
        // Given
        when(folderJpaRepository.findByCompletePath("/unknown")).thenReturn(Optional.empty());

        // When
        List<UUID> result = adapter.getFolderGroupsIdByCompletePath("/unknown");

        // Then
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("findAllDescendants : Folder name wildcards are escaped")
    void findAllDescendants_shouldEscapeTheLikeWildcardsOfTheFolderName() {
        // Given
        when(folderJpaRepository.findAllByCompletePathPrefix(any())).thenReturn(List.of());

        // When
        adapter.findAllDescendants("/reports_2026/100%!");

        // Then: only the trailing joker is left unescaped
        ArgumentCaptor<String> prefix = ArgumentCaptor.forClass(String.class);
        verify(folderJpaRepository).findAllByCompletePathPrefix(prefix.capture());
        assertThat(prefix.getValue()).isEqualTo("/reports!_2026/100!%!!/%");
    }
}
