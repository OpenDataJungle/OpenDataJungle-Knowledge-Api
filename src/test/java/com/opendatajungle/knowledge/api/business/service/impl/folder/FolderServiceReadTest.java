package com.opendatajungle.knowledge.api.business.service.impl.folder;

import com.opendatajungle.commons.business.exception.NotFoundException;
import com.opendatajungle.knowledge.api.business.model.Folder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

class FolderServiceReadTest extends FolderServiceTestBase {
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
    @DisplayName("listRoots : Path is normalized before listing")
    void listRoots_shouldListUnderTheNormalizedPath() {
        // Given
        Folder folder = new Folder("docs", "/root", List.of(), ALICE_ID);
        when(folderRepository.findAllRootsWithAccessControl("/root")).thenReturn(List.of(folder));

        // When
        List<Folder> result = service.listRoots("root//");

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
