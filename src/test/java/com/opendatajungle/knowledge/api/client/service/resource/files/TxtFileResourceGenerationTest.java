package com.opendatajungle.knowledge.api.client.service.resource.files;

import com.opendatajungle.commons.business.exception.ParamException;
import com.opendatajungle.knowledge.api.business.model.Resource;
import com.opendatajungle.knowledge.api.business.service.ResourceUseCase;
import com.opendatajungle.knowledge.api.client.dto.CreateResourceRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TxtFileResourceGenerationTest {

    @Mock
    private ResourceUseCase resourceUseCase;

    @InjectMocks
    private TxtFileResourceGeneration generation;

    @Test
    void getFileExtension_shouldReturnTxt() {
        assertThat(generation.getFileExtension()).isEqualTo("TXT");
    }

    @Test
    @DisplayName("processResource : File resource is built and created")
    void processResource_shouldPopulateResourceFromFile_andDelegateToUseCase() throws Exception {
        // Given
        UUID folderId = UUID.randomUUID();
        MultipartFile file = new MockMultipartFile("file", "../secret/notes.txt", null, "hello world".getBytes());
        CreateResourceRequest request = new CreateResourceRequest("notes", null, null, "file", null, folderId);
        Resource resource = new Resource();
        resource.setName("notes");
        when(resourceUseCase.createResource(any(Resource.class))).thenReturn(resource);

        // When
        Resource result = generation.processResource(resource, request, file);

        // Then
        assertThat(result.getContent()).isEqualTo("hello world");
        assertThat(result.getSourceType()).isEqualTo("FILE");
        assertThat(result.getSourceName()).isEqualTo("notes.txt");
        assertThat(result.getContentType()).isEqualTo(MediaType.TEXT_PLAIN_VALUE);
        assertThat(result.getSize()).isEqualTo(file.getSize());
        assertThat(result.getFolderId()).isEqualTo(folderId);
        verify(resourceUseCase).createResource(resource);
    }

    @Test
    @DisplayName("processResource : Windows path is stripped from file name")
    void processResource_shouldSanitizeFileName_whenOriginalFilenameContainsWindowsPath() throws Exception {
        // Given
        MultipartFile file = new MockMultipartFile("file", "C:\\Windows\\System32\\evil.txt", null, "hello".getBytes());
        CreateResourceRequest request = new CreateResourceRequest("notes", null, null, "file", null, null);
        Resource resource = new Resource();
        resource.setName("notes");
        when(resourceUseCase.createResource(any(Resource.class))).thenReturn(resource);

        // When
        Resource result = generation.processResource(resource, request, file);

        // Then
        assertThat(result.getSourceName()).isEqualTo("evil.txt");
    }

    @Test
    @DisplayName("processResource : Null file name is rejected")
    void processResource_shouldThrowParamException_whenOriginalFilenameIsNull() {
        // Given
        MultipartFile file = new MockMultipartFile("file", null, null, "hello".getBytes());
        CreateResourceRequest request = new CreateResourceRequest("notes", null, null, "file", null, null);
        Resource resource = new Resource();
        resource.setName("notes");

        // When & Then
        assertThatThrownBy(() -> generation.processResource(resource, request, file))
                .isInstanceOf(ParamException.class)
                .satisfies(ex -> assertThat(((ParamException) ex).getField()).isEqualTo("file"));
    }

    @Test
    @DisplayName("processResource : Blank file name is rejected")
    void processResource_shouldThrowParamException_whenOriginalFilenameIsBlank() {
        // Given
        MultipartFile file = new MockMultipartFile("file", " ", null, "hello".getBytes());
        CreateResourceRequest request = new CreateResourceRequest("notes", null, null, "file", null, null);
        Resource resource = new Resource();
        resource.setName("notes");

        // When & Then
        assertThatThrownBy(() -> generation.processResource(resource, request, file))
                .isInstanceOf(ParamException.class)
                .satisfies(ex -> assertThat(((ParamException) ex).getField()).isEqualTo("file"));
    }

    @Test
    @DisplayName("processResource : File name blank after sanitizing is rejected")
    void processResource_shouldThrowParamException_whenSanitizedFileNameIsBlank() {
        // Given
        MultipartFile file = new MockMultipartFile("file", " / ", null, "hello".getBytes());
        CreateResourceRequest request = new CreateResourceRequest("notes", null, null, "file", null, null);
        Resource resource = new Resource();
        resource.setName("notes");

        // When & Then
        assertThatThrownBy(() -> generation.processResource(resource, request, file))
                .isInstanceOf(ParamException.class)
                .satisfies(ex -> assertThat(((ParamException) ex).getField()).isEqualTo("file"));
    }

    @Test
    @DisplayName("processResource : Blank resource name is rejected for a file")
    void processResource_shouldThrowParamException_whenResourceNameIsBlank() {
        // Given
        MultipartFile file = new MockMultipartFile("file", "notes.txt", "text/plain", "hello".getBytes());
        CreateResourceRequest request = new CreateResourceRequest(" ", null, null, "file", null, null);
        Resource resource = new Resource();
        resource.setName(" ");

        // When & Then
        assertThatThrownBy(() -> generation.processResource(resource, request, file))
                .isInstanceOf(ParamException.class)
                .satisfies(ex -> assertThat(((ParamException) ex).getField()).isEqualTo("name"));
    }

    @Test
    @DisplayName("processResource : Blank file content is rejected")
    void processResource_shouldThrowParamException_whenFileContentIsBlank() {
        // Given
        MultipartFile file = new MockMultipartFile("file", "notes.txt", "text/plain", " ".getBytes());
        CreateResourceRequest request = new CreateResourceRequest("notes", null, null, "file", null, null);
        Resource resource = new Resource();
        resource.setName("notes");

        // When & Then
        assertThatThrownBy(() -> generation.processResource(resource, request, file))
                .isInstanceOf(ParamException.class)
                .satisfies(ex -> assertThat(((ParamException) ex).getField()).isEqualTo("file"));
    }
}
