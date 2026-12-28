package com.opendatajungle.knowledge.api.business.service.impl;

import com.opendatajungle.commons.business.exception.NotFoundException;
import com.opendatajungle.commons.business.exception.ParamException;
import com.opendatajungle.knowledge.api.business.exception.VectorizationException;
import com.opendatajungle.knowledge.api.business.model.Folder;
import com.opendatajungle.knowledge.api.business.model.Resource;
import com.opendatajungle.knowledge.api.business.model.ResourceStatus;
import com.opendatajungle.knowledge.api.business.repository.ResourceRepository;
import com.opendatajungle.knowledge.api.business.repository.VectorStoreRepository;
import com.opendatajungle.knowledge.api.business.service.FolderUseCase;
import com.opendatajungle.knowledge.api.business.service.ReferenceDataUseCase;
import org.junit.jupiter.api.BeforeEach;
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
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ResourceServiceTest {
    private static final UUID ALICE_ID = UUID.fromString("a11ce000-0000-0000-0000-000000000001");

    private static final UUID BOB_ID = UUID.fromString("b0b00000-0000-0000-0000-000000000002");

    @Mock
    private ResourceRepository resourceRepository;

    @Mock
    private VectorStoreRepository vectorRepository;

    @Mock
    private FolderUseCase folderUseCase;

    @Mock
    private ReferenceDataUseCase referenceDataUseCase;

    @InjectMocks
    private ResourceService service;

    @BeforeEach
    void setUp() {
        lenient().when(referenceDataUseCase.getCurrentUserId()).thenReturn(ALICE_ID);
    }

    @Test
    @DisplayName("createResource : Resource without folder goes to default folder")
    void createResource_shouldAssignDefaultFolder_whenFolderIdIsNull() {
        // Given
        Resource resource = new Resource("doc", "content", "text/plain", null);
        UUID defaultFolderId = UUID.randomUUID();
        Folder defaultFolder = new Folder(defaultFolderId, "default", "/", List.of(), ALICE_ID);
        when(folderUseCase.getOrCreateDefaultFolder()).thenReturn(defaultFolder);
        when(resourceRepository.save(any(Resource.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // When
        Resource result = service.createResource(resource);

        // Then
        assertThat(result.getFolderId()).isEqualTo(defaultFolderId);
        assertThat(result.getCreatedByUserId()).isEqualTo(ALICE_ID);
        assertThat(result.getStatus()).isEqualTo(ResourceStatus.VECTORIZED);
    }

    @Test
    void createResource_shouldThrowNotFoundException_whenNoWriteAccessToSpecifiedFolder() {
        // Given
        UUID folderId = UUID.randomUUID();
        Resource resource = new Resource("doc", "content", "text/plain", null);
        resource.setFolderId(folderId);
        when(folderUseCase.hasCurrentUserWriteAccess(folderId)).thenReturn(false);

        // When & Then
        assertThatThrownBy(() -> service.createResource(resource))
                .isInstanceOf(NotFoundException.class);
    }



    @Test
    @DisplayName("createResource : Vectorization failure marks resource as error")
    void createResource_shouldMarkErrorAndThrowVectorizationException_whenVectorizationFails() {
        // Given
        Resource resource = new Resource("doc", "content", "text/plain", null);
        Folder defaultFolder = new Folder(UUID.randomUUID(), "default", "/", List.of(), ALICE_ID);
        when(folderUseCase.getOrCreateDefaultFolder()).thenReturn(defaultFolder);
        when(resourceRepository.save(any(Resource.class))).thenAnswer(invocation -> invocation.getArgument(0));
        doThrow(new RuntimeException("embedding failed")).when(vectorRepository).addResource(any(Resource.class));
        ArgumentCaptor<Resource> resourceCaptor = ArgumentCaptor.forClass(Resource.class);

        // When & Then
        assertThatThrownBy(() -> service.createResource(resource))
                .isInstanceOf(VectorizationException.class);

        verify(resourceRepository).updateStatus(resourceCaptor.capture());
        assertThat(resourceCaptor.getValue().getStatus()).isEqualTo(ResourceStatus.ERROR);
    }

    @Test
    void findById_shouldDelegateToRepository() {
        // Given
        UUID id = UUID.randomUUID();
        Resource resource = new Resource();
        when(resourceRepository.findByIdWithAccessControl(id)).thenReturn(Optional.of(resource));

        // When
        Optional<Resource> result = service.findById(id);

        // Then
        assertThat(result).contains(resource);
    }

    @Test
    void findAll_shouldDelegateToRepository() {
        // Given
        Resource resource = new Resource();
        when(resourceRepository.findAllWithAccessControl()).thenReturn(List.of(resource));

        // When
        List<Resource> result = service.findAll();

        // Then
        assertThat(result).containsExactly(resource);
    }

    @Test
    void findByStatus_shouldDelegateToRepository() {
        // Given
        Resource resource = new Resource();
        when(resourceRepository.findByStatusWithAccessControl(ResourceStatus.VECTORIZED)).thenReturn(List.of(resource));

        // When
        List<Resource> result = service.findByStatus(ResourceStatus.VECTORIZED);

        // Then
        assertThat(result).containsExactly(resource);
    }

    @Test
    void searchResources_shouldThrowParamException_whenNameAndPathAreBothBlank() {
        // When & Then
        assertThatThrownBy(() -> service.searchResources(" ", null))
                .isInstanceOf(ParamException.class)
                .satisfies(ex -> assertThat(((ParamException) ex).getCode()).isEqualTo("REQUIRED"));
    }

    @Test
    void searchResources_shouldDelegateToRepository_whenNameIsProvided() {
        // Given
        Resource resource = new Resource();
        when(resourceRepository.searchWithAccessControl("report", null)).thenReturn(List.of(resource));

        // When
        List<Resource> result = service.searchResources("report", null);

        // Then
        assertThat(result).containsExactly(resource);
    }

    @Test
    void searchResources_shouldDelegateToRepository_whenPathIsProvided() {
        // Given
        Resource resource = new Resource();
        when(resourceRepository.searchWithAccessControl(null, "/docs")).thenReturn(List.of(resource));

        // When
        List<Resource> result = service.searchResources(null, "/docs");

        // Then
        assertThat(result).containsExactly(resource);
    }

    @Test
    @DisplayName("deleteResource : Folder write access allows deletion")
    void deleteResource_shouldDeleteVectorsAndResource_whenFolderGrantsWriteAccess() {
        // Given
        UUID id = UUID.randomUUID();
        UUID folderId = UUID.randomUUID();
        Resource resource = new Resource("doc", "content", "text/plain", null);
        resource.setId(id);
        resource.setCreatedByUserId(BOB_ID);
        resource.setFolderId(folderId);
        when(resourceRepository.findByIdWithAccessControl(id)).thenReturn(Optional.of(resource));
        when(folderUseCase.hasCurrentUserWriteAccess(folderId)).thenReturn(true);

        // When
        service.deleteResource(id);

        // Then
        verify(vectorRepository).deleteResource(id);
        verify(resourceRepository).deleteById(id);
    }

    @Test
    void deleteResource_shouldThrowNotFoundException_whenResourceDoesNotExist() {
        // Given
        UUID id = UUID.randomUUID();
        when(resourceRepository.findByIdWithAccessControl(id)).thenReturn(Optional.empty());

        // When & Then
        assertThatThrownBy(() -> service.deleteResource(id))
                .isInstanceOf(NotFoundException.class);
        verify(vectorRepository, never()).deleteResource(any());
    }

    @Test
    @DisplayName("deleteResource : Deletion without write access is not found")
    void deleteResource_shouldThrowNotFoundException_whenCurrentUserHasNoWriteAccess() {
        // Given
        UUID id = UUID.randomUUID();
        UUID folderId = UUID.randomUUID();
        Resource resource = new Resource("doc", "content", "text/plain", null);
        resource.setId(id);
        resource.setCreatedByUserId(BOB_ID);
        resource.setFolderId(folderId);
        when(resourceRepository.findByIdWithAccessControl(id)).thenReturn(Optional.of(resource));
        when(folderUseCase.hasCurrentUserWriteAccess(folderId)).thenReturn(false);

        // When & Then
        assertThatThrownBy(() -> service.deleteResource(id))
                .isInstanceOf(NotFoundException.class);
        verify(vectorRepository, never()).deleteResource(any());
    }

    @Test
    @DisplayName("deleteResource : Resource without folder cannot be deleted")
    void deleteResource_shouldThrowNotFoundException_whenFolderIdIsNull() {
        // Given: a resource is only ever reached through its folder
        UUID id = UUID.randomUUID();
        Resource resource = new Resource("doc", "content", "text/plain", null);
        resource.setId(id);
        resource.setCreatedByUserId(BOB_ID);
        resource.setFolderId(null);
        when(resourceRepository.findByIdWithAccessControl(id)).thenReturn(Optional.of(resource));

        // When & Then
        assertThatThrownBy(() -> service.deleteResource(id))
                .isInstanceOf(NotFoundException.class);
        verify(vectorRepository, never()).deleteResource(any());
        verify(folderUseCase, never()).hasCurrentUserWriteAccess(any());
    }

    @Test
    @DisplayName("reprocessResource : Reprocessing replaces vectors")
    void reprocessResource_shouldDeleteOldVectorsAndReVectorize() {
        // Given
        UUID id = UUID.randomUUID();
        UUID folderId = UUID.randomUUID();
        Resource resource = new Resource("doc", "content", "text/plain", null);
        resource.setId(id);
        resource.setCreatedByUserId(ALICE_ID);
        resource.setFolderId(folderId);
        when(resourceRepository.findByIdWithAccessControl(id)).thenReturn(Optional.of(resource));
        when(folderUseCase.hasCurrentUserWriteAccess(folderId)).thenReturn(true);
        when(resourceRepository.save(any(Resource.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // When
        Resource result = service.reprocessResource(id);

        // Then
        assertThat(result.getStatus()).isEqualTo(ResourceStatus.VECTORIZED);
        verify(vectorRepository).deleteResource(id);
        verify(vectorRepository).addResource(resource);
    }

    @Test
    @DisplayName("renameResource : Folder write access allows renaming")
    void renameResource_shouldUpdateName_whenFolderGrantsWriteAccess() {
        // Given
        UUID id = UUID.randomUUID();
        UUID folderId = UUID.randomUUID();
        Resource resource = new Resource("doc", "content", "text/plain", null);
        resource.setId(id);
        resource.setCreatedByUserId(ALICE_ID);
        resource.setFolderId(folderId);
        when(resourceRepository.findByIdWithAccessControl(id)).thenReturn(Optional.of(resource));
        when(folderUseCase.hasCurrentUserWriteAccess(folderId)).thenReturn(true);

        // When
        service.renameResource(id, "new-name");

        // Then
        verify(resourceRepository).updateName(id, "new-name");
    }

    @Test
    @DisplayName("reprocessResource : Reprocessing without write access is not found")
    void reprocessResource_shouldThrowNotFoundException_whenCurrentUserHasNoWriteAccess() {
        // Given
        UUID id = givenReadOnlyResource();

        // When & Then
        assertThatThrownBy(() -> service.reprocessResource(id))
                .isInstanceOf(NotFoundException.class);
        verify(vectorRepository, never()).deleteResource(any());
        verify(resourceRepository, never()).save(any());
    }

    @Test
    @DisplayName("renameResource : Renaming without write access is not found")
    void renameResource_shouldThrowNotFoundException_whenCurrentUserHasNoWriteAccess() {
        // Given
        UUID id = givenReadOnlyResource();

        // When & Then
        assertThatThrownBy(() -> service.renameResource(id, "new-name"))
                .isInstanceOf(NotFoundException.class);
        verify(resourceRepository, never()).updateName(any(), any());
    }

    private UUID givenReadOnlyResource() {
        // Alice created the resource, which grants her nothing without write access to its folder
        Resource resource = new Resource("doc", "content", "text/plain", null);
        resource.setId(UUID.randomUUID());
        resource.setCreatedByUserId(ALICE_ID);
        resource.setFolderId(UUID.randomUUID());
        when(resourceRepository.findByIdWithAccessControl(resource.getId())).thenReturn(Optional.of(resource));
        when(folderUseCase.hasCurrentUserWriteAccess(resource.getFolderId())).thenReturn(false);
        return resource.getId();
    }
}
