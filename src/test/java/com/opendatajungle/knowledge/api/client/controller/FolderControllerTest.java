package com.opendatajungle.knowledge.api.client.controller;

import com.opendatajungle.knowledge.api.business.model.Folder;
import com.opendatajungle.knowledge.api.business.service.FolderUseCase;
import com.opendatajungle.knowledge.api.client.dto.FolderRequest;
import com.opendatajungle.knowledge.api.client.dto.FolderResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FolderControllerTest {
    private static final UUID ALICE_ID = UUID.fromString("a11ce000-0000-0000-0000-000000000001");


    @Mock
    private FolderUseCase folderUseCase;

    @InjectMocks
    private FolderController controller;

    @Test
    @DisplayName("create : Creation request is mapped to a folder")
    void create_shouldBuildFolderFromRequest_andDelegateToUseCase() {
        // Given
        FolderRequest request = new FolderRequest("docs", "/root", List.of(UUID.randomUUID()));
        Folder created = aFolder();
        ArgumentCaptor<Folder> folderCaptor = ArgumentCaptor.forClass(Folder.class);
        when(folderUseCase.create(folderCaptor.capture())).thenReturn(created);

        // When
        FolderResponse response = controller.create(request);

        // Then
        assertThat(response.getId()).isEqualTo(created.getId());
        assertThat(response.getName()).isEqualTo(created.getName());
        Folder captured = folderCaptor.getValue();
        assertThat(captured.getName()).isEqualTo("docs");
        assertThat(captured.getPath()).isEqualTo("/root");
        assertThat(captured.getGroupIds()).isEqualTo(request.groupIds());
    }

    @Test
    void listAll_shouldMapEveryFolder() {
        // Given
        Folder first = aFolder();
        Folder second = aFolder();
        when(folderUseCase.listAll()).thenReturn(List.of(first, second));

        // When
        List<FolderResponse> responses = controller.listAll();

        // Then
        assertThat(responses).hasSize(2);
        assertThat(responses.get(0).getId()).isEqualTo(first.getId());
        assertThat(responses.get(1).getId()).isEqualTo(second.getId());
    }

    @Test
    void getMyDefaultFolder_shouldReturnDefaultFolderIdAndCompletePath() {
        // Given
        Folder folder = aFolder();
        when(folderUseCase.getOrCreateDefaultFolder()).thenReturn(folder);

        // When
        FolderResponse response = controller.getMyDefaultFolder();

        // Then
        assertThat(response.getId()).isEqualTo(folder.getId());
        assertThat(response.getCompletePath()).isEqualTo(folder.getCompletePath());
    }

    @Test
    @DisplayName("getById : Folder response carries all fields")
    void getById_shouldReturnFolderMappedToAllResponseFields() {
        // Given
        UUID id = UUID.randomUUID();
        UUID parentId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2024-01-01T10:00:00Z");
        Instant updatedAt = Instant.parse("2024-06-01T12:30:00Z");
        Folder folder = new Folder(id, "docs", "/root", parentId, List.of(groupId), ALICE_ID, createdAt, updatedAt);
        when(folderUseCase.getById(id)).thenReturn(folder);

        // When
        FolderResponse response = controller.getById(id);

        // Then
        assertThat(response.getId()).isEqualTo(id);
        assertThat(response.getName()).isEqualTo("docs");
        assertThat(response.getPath()).isEqualTo("/root");
        assertThat(response.getCompletePath()).isEqualTo(folder.getCompletePath());
        assertThat(response.getParentId()).isEqualTo(parentId);
        assertThat(response.getGroupIds()).isEqualTo(List.of(groupId));
        assertThat(response.getCreatedByUserId()).isEqualTo(ALICE_ID);
        assertThat(response.getCreatedAt()).isEqualTo(createdAt);
        assertThat(response.getUpdatedAt()).isEqualTo(updatedAt);
    }

    @Test
    @DisplayName("listRoots : Every root under the path is mapped")
    void listRoots_shouldMapEveryRoot() {
        // Given
        Folder first = aFolder();
        Folder second = aFolder();
        when(folderUseCase.listRoots("/root")).thenReturn(List.of(first, second));

        // When
        List<FolderResponse> responses = controller.listRoots("/root");

        // Then
        assertThat(responses).extracting(FolderResponse::getId).containsExactly(first.getId(), second.getId());
    }

    @Test
    void findAllChildren_shouldMapEveryChild() {
        // Given
        UUID parentId = UUID.randomUUID();
        Folder first = aFolder();
        Folder second = aFolder();
        when(folderUseCase.findAllChildren(parentId)).thenReturn(List.of(first, second));

        // When
        List<FolderResponse> responses = controller.findAllChildren(parentId);

        // Then
        assertThat(responses).hasSize(2);
        assertThat(responses.get(0).getId()).isEqualTo(first.getId());
        assertThat(responses.get(1).getId()).isEqualTo(second.getId());
    }

    @Test
    @DisplayName("update : Update request is mapped with path id")
    void update_shouldSetIdNameAndPathAndGroupIds_beforeDelegating() {
        // Given
        UUID id = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        FolderRequest request = new FolderRequest("renamed", "/new-path", List.of(groupId));
        Folder updated = aFolder();
        ArgumentCaptor<Folder> folderCaptor = ArgumentCaptor.forClass(Folder.class);
        when(folderUseCase.update(folderCaptor.capture())).thenReturn(updated);

        // When
        FolderResponse response = controller.update(id, request);

        // Then
        assertThat(response.getId()).isEqualTo(updated.getId());
        Folder captured = folderCaptor.getValue();
        assertThat(captured.getId()).isEqualTo(id);
        assertThat(captured.getName()).isEqualTo("renamed");
        assertThat(captured.getPath()).isEqualTo("/new-path");
        assertThat(captured.getGroupIds()).isEqualTo(List.of(groupId));
        assertThat(captured.getCreatedByUserId()).isNull();
    }

    @Test
    void delete_shouldDelegateToUseCase() {
        // Given
        UUID id = UUID.randomUUID();

        // When
        controller.delete(id);

        // Then
        verify(folderUseCase).delete(id);
    }

    private static Folder aFolder() {
        return new Folder(UUID.randomUUID(), "docs", "/root", List.of(), ALICE_ID);
    }
}
