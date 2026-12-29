package com.opendatajungle.knowledge.api.business.service.impl.folder;

import com.opendatajungle.commons.business.exception.NotFoundException;
import com.opendatajungle.commons.business.exception.ParamException;
import com.opendatajungle.knowledge.api.business.model.Folder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FolderServiceDeleteTest extends FolderServiceTestBase {
    @Test
    @DisplayName("delete : Writable folder is deleted")
    void delete_shouldDeleteFolder_whenCurrentUserHasWriteAccess() {
        // Given
        UUID id = UUID.randomUUID();
        Folder existing = new Folder(id, "docs", "/", List.of(), ALICE_ID);
        when(folderRepository.hasCurrentUserWriteAccess(id)).thenReturn(true);
        when(folderRepository.findById(id)).thenReturn(Optional.of(existing));
        when(folderRepository.hasCurrentUserWriteAccessToDescendants(id)).thenReturn(true);

        // When
        service.delete(id);

        // Then
        verify(folderRepository).deleteById(id);
    }

    @Test
    @DisplayName("delete : Folder with an unwritable descendant is kept")
    void delete_shouldThrowParamException_whenADescendantIsNotWritable() {
        // Given
        Folder folder = givenWritableFolder(new Folder(UUID.randomUUID(), "docs", "/", List.of(UUID.randomUUID()), ALICE_ID));
        when(folderRepository.hasCurrentUserWriteAccessToDescendants(folder.getId())).thenReturn(false);

        // When & Then
        assertThatThrownBy(() -> service.delete(folder.getId()))
                .isInstanceOf(ParamException.class)
                .extracting(e -> ((ParamException) e).getCode())
                .isEqualTo("FOLDER_CONTENT_ACCESS_DENIED");
        verify(folderRepository, never()).deleteById(any());
    }

    @Test
    @DisplayName("delete : Owner deletes a folder of the personal space")
    void delete_shouldDeleteFolder_whenInThePersonalSpaceOfTheCaller() {
        // Given: nothing in a personal space carries a group, so the group check would always refuse
        Folder folder = givenWritableFolder(
                new Folder(UUID.randomUUID(), "notes", Folder.personalPathOf(ALICE_ID), List.of(), ALICE_ID));

        // When
        service.delete(folder.getId());

        // Then
        verify(folderRepository).deleteById(folder.getId());
        verify(folderRepository, never()).hasCurrentUserWriteAccessToDescendants(any());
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
    void delete_shouldThrowNotFoundException_whenNoWriteAccess() {
        // Given
        UUID id = UUID.randomUUID();
        when(folderRepository.hasCurrentUserWriteAccess(id)).thenReturn(false);

        // When & Then
        assertThatThrownBy(() -> service.delete(id))
                .isInstanceOf(NotFoundException.class);
        verify(folderRepository, never()).deleteById(any());
    }
}
