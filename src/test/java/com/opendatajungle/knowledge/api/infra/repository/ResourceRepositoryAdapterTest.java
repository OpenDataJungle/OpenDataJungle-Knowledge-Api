package com.opendatajungle.knowledge.api.infra.repository;

import com.opendatajungle.commons.business.exception.NotFoundException;
import com.opendatajungle.knowledge.api.business.model.Folder;
import com.opendatajungle.knowledge.api.business.model.Resource;
import com.opendatajungle.knowledge.api.business.model.ResourceStatus;
import com.opendatajungle.knowledge.api.business.service.ReferenceDataUseCase;
import com.opendatajungle.knowledge.api.infra.entity.ResourceEntity;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ResourceRepositoryAdapterTest {

    private static final UUID ALICE_ID = UUID.fromString("a11ce000-0000-0000-0000-000000000001");
    private static final String ALICE_PERSONAL_FOLDER = Folder.personalPathOf(ALICE_ID);

    @Mock
    private ResourceJpaRepository jpaRepository;

    @Mock
    private ReferenceDataUseCase referenceDataUseCase;

    @InjectMocks
    private ResourceRepositoryAdapter adapter;

    private void givenCurrentUser(UUID userId) {
        lenient().when(referenceDataUseCase.getCurrentUserId()).thenReturn(userId);
    }

    @Test
    void save_shouldPersistEntityAndReturnMappedResource() {
        // Given
        Resource resource = new Resource("doc", "content", "text/plain", null);
        ResourceEntity savedEntity = new ResourceEntity();
        savedEntity.setId(UUID.randomUUID());
        savedEntity.setName("doc");
        when(jpaRepository.saveAndFlush(any(ResourceEntity.class))).thenReturn(savedEntity);

        // When
        Resource result = adapter.save(resource);

        // Then
        assertThat(result.getId()).isEqualTo(savedEntity.getId());
        assertThat(result.getName()).isEqualTo(savedEntity.getName());
    }

    @Test
    @DisplayName("save : Saved resource keeps its folder and its creator")
    void save_shouldCarryTheFolderAndTheCreatorToTheRow() {
        // Given: the folder is what the whole access model hangs on, the creator is the attribution
        UUID folderId = UUID.randomUUID();
        Resource resource = new Resource("doc", "content", "text/plain", null);
        resource.setFolderId(folderId);
        resource.setCreatedByUserId(ALICE_ID);
        when(jpaRepository.saveAndFlush(any(ResourceEntity.class))).thenReturn(new ResourceEntity());

        // When
        adapter.save(resource);

        // Then
        ArgumentCaptor<ResourceEntity> captor = ArgumentCaptor.forClass(ResourceEntity.class);
        verify(jpaRepository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getFolderId()).isEqualTo(folderId);
        assertThat(captor.getValue().getCreatedByUserId()).isEqualTo(ALICE_ID);
    }

    @Test
    @DisplayName("findByIdWithAccessControl : Accessible resource is found by id")
    void findByIdWithAccessControl_shouldReturnMappedResource_whenFound() {
        // Given
        UUID id = UUID.randomUUID();
        ResourceEntity entity = new ResourceEntity();
        entity.setId(id);
        givenCurrentUser(ALICE_ID);
        when(jpaRepository.findWithAccessControl(id.toString(), null, null, null, ALICE_ID, ALICE_PERSONAL_FOLDER))
                .thenReturn(List.of(entity));

        // When
        Optional<Resource> result = adapter.findByIdWithAccessControl(id);

        // Then
        assertThat(result).isPresent();
        assertThat(result.get().getId()).isEqualTo(id);
    }

    @Test
    @DisplayName("findByIdWithAccessControl : Unreachable resource is absent")
    void findByIdWithAccessControl_shouldReturnEmpty_whenNotFound() {
        // Given
        UUID id = UUID.randomUUID();
        givenCurrentUser(ALICE_ID);
        when(jpaRepository.findWithAccessControl(id.toString(), null, null, null, ALICE_ID, ALICE_PERSONAL_FOLDER))
                .thenReturn(List.of());

        // When
        Optional<Resource> result = adapter.findByIdWithAccessControl(id);

        // Then: absent, and asked for with the caller's own identity and personal path, nothing wider
        assertThat(result).isEmpty();
        verify(jpaRepository).findWithAccessControl(id.toString(), null, null, null, ALICE_ID, ALICE_PERSONAL_FOLDER);
        verifyNoMoreInteractions(jpaRepository);
    }

    @Test
    @DisplayName("findByIdWithAccessControl : Ambiguous id is an error, not a pick")
    void findByIdWithAccessControl_shouldFail_whenSeveralResourcesShareTheId() {
        // Given
        UUID id = UUID.randomUUID();
        ResourceEntity first = new ResourceEntity();
        first.setId(id);
        ResourceEntity second = new ResourceEntity();
        second.setId(id);
        givenCurrentUser(ALICE_ID);
        when(jpaRepository.findWithAccessControl(id.toString(), null, null, null, ALICE_ID, ALICE_PERSONAL_FOLDER))
                .thenReturn(List.of(first, second));

        // When & Then
        assertThatThrownBy(() -> adapter.findByIdWithAccessControl(id))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(id.toString());
    }

    @Test
    @DisplayName("findAllWithAccessControl : Accessible resources are mapped")
    void findAllWithAccessControl_shouldReturnMappedResource() {
        // Given
        ResourceEntity entity = new ResourceEntity();
        entity.setId(UUID.randomUUID());
        givenCurrentUser(ALICE_ID);
        when(jpaRepository.findWithAccessControl(isNull(), isNull(), isNull(), isNull(), eq(ALICE_ID), eq(ALICE_PERSONAL_FOLDER)))
                .thenReturn(List.of(entity));

        // When
        List<Resource> result = adapter.findAllWithAccessControl();

        // Then
        assertThat(result).extracting(Resource::getId).containsExactly(entity.getId());
    }

    @Test
    @DisplayName("findByStatusWithAccessControl : Status filter is scoped to the caller")
    void findByStatusWithAccessControl_shouldReturnMappedResource() {
        // Given
        ResourceEntity entity = new ResourceEntity();
        entity.setId(UUID.randomUUID());
        givenCurrentUser(ALICE_ID);
        when(jpaRepository.findWithAccessControl(isNull(), eq("VECTORIZED"), isNull(), isNull(), eq(ALICE_ID), eq(ALICE_PERSONAL_FOLDER)))
                .thenReturn(List.of(entity));

        // When
        List<Resource> result = adapter.findByStatusWithAccessControl(ResourceStatus.VECTORIZED);

        // Then
        assertThat(result).extracting(Resource::getId).containsExactly(entity.getId());
    }

    @Test
    @DisplayName("searchWithAccessControl : Search filters are scoped to the caller")
    void searchWithAccessControl_shouldReturnMappedResource() {
        // Given
        ResourceEntity entity = new ResourceEntity();
        entity.setId(UUID.randomUUID());
        givenCurrentUser(ALICE_ID);
        when(jpaRepository.findWithAccessControl(isNull(), isNull(), eq("report"), eq("/docs"), eq(ALICE_ID), eq(ALICE_PERSONAL_FOLDER)))
                .thenReturn(List.of(entity));

        // When
        List<Resource> result = adapter.searchWithAccessControl("report", "/docs");

        // Then
        assertThat(result).extracting(Resource::getId).containsExactly(entity.getId());
    }

    @Test
    void deleteById_shouldDelegate() {
        // Given
        UUID id = UUID.randomUUID();

        // When
        adapter.deleteById(id);

        // Then
        verify(jpaRepository).deleteById(id);
    }

    @Test
    void updateStatus_shouldDelegate() {
        // Given
        Resource resource = new Resource("doc", "content", "text/plain", null);
        resource.setId(UUID.randomUUID());
        resource.setStatus(ResourceStatus.ERROR);

        // When
        adapter.updateStatus(resource);

        // Then
        verify(jpaRepository).updateStatus(resource.getId(), ResourceStatus.ERROR);
    }

    @Test
    void updateName_shouldUpdateNameOnExistingEntity() {
        // Given
        UUID id = UUID.randomUUID();
        ResourceEntity entity = new ResourceEntity();
        entity.setId(id);
        entity.setName("old-name");
        when(jpaRepository.findById(id)).thenReturn(Optional.of(entity));

        // When
        adapter.updateName(id, "new-name");

        // Then
        ArgumentCaptor<ResourceEntity> captor = ArgumentCaptor.forClass(ResourceEntity.class);
        verify(jpaRepository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getName()).isEqualTo("new-name");
    }

    @Test
    void updateName_shouldThrowNotFoundException_whenResourceDoesNotExist() {
        // Given
        UUID id = UUID.randomUUID();
        when(jpaRepository.findById(id)).thenReturn(Optional.empty());

        // When & Then
        assertThatThrownBy(() -> adapter.updateName(id, "new-name"))
                .isInstanceOf(NotFoundException.class);
    }

}
