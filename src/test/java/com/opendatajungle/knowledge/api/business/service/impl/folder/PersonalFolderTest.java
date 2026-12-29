package com.opendatajungle.knowledge.api.business.service.impl.folder;

import com.opendatajungle.commons.business.exception.AccessDeniedException;
import com.opendatajungle.knowledge.api.business.model.Folder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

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

class PersonalFolderTest extends FolderServiceTestBase {
    private static final UUID PERSONAL_NAMESPACE_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");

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

    private void givenPersonalFoldersNamespace() {
        lenient().when(folderRepository.findFolderIdByCompletePath(Folder.PERSONAL_FOLDERS_PATH))
                .thenReturn(Optional.of(PERSONAL_NAMESPACE_ID));
    }
}
