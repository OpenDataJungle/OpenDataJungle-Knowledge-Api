package com.opendatajungle.knowledge.api.client.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.opendatajungle.knowledge.api.client.dto.CreateResourceRequest;
import com.opendatajungle.knowledge.api.client.dto.FolderRequest;
import com.opendatajungle.knowledge.api.client.dto.SearchRequest;
import com.opendatajungle.knowledge.api.infra.repository.ReferenceDataRepository;
import com.opendatajungle.knowledge.api.testconfig.TestDataLoader;
import com.opendatajungle.knowledge.api.testconfig.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@Import(TestcontainersConfiguration.class)
class FolderControllerIT {
    private static final UUID CURRENT_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID ROOT_GROUP_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    public static final String FOLDERS_PATH = "/api/v1/folders";
    public static final String RESOURCES_PATH = "/api/v1/resources";
    public static final String ROOT_FOLDER_ID = "00000000-0000-0000-0000-000000000001";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TestDataLoader testDataLoader;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @MockitoBean
    private ReferenceDataRepository referenceDataRepository;

    @MockitoBean
    private EmbeddingModel embeddingModel;

    @BeforeEach
    void setUp() {
        // The seeded reference-data user that owns ROOT and the test fixtures; the new
        // created_by_user_id foreign key requires the caller to resolve to a real row.
        when(referenceDataRepository.getCurrentUserId()).thenReturn(CURRENT_USER_ID);
        when(referenceDataRepository.getGroupWriteAccess()).thenReturn(List.of(ROOT_GROUP_ID));

        testDataLoader.cleanDatabase();

        when(embeddingModel.embed(anyString())).thenReturn(testDataLoader.createDefaultEmbeddingFloatVector());
        when(embeddingModel.embed(anyList(), any(), any()))
                .thenAnswer(invocation -> {
                    List<?> documents = invocation.getArgument(0);
                    return documents.stream()
                            .map(_ -> testDataLoader.createDefaultEmbeddingFloatVector())
                            .toList();
                });
    }

    @Test
    @DisplayName("create : Folder creation returns parent and creator")
    void create_shouldCreateFolder_whenValidRequest() throws Exception {
        // Given
        FolderRequest request = new FolderRequest("subfolder", "/", null);

        // When & Then
        mockMvc.perform(post(FOLDERS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id", notNullValue()))
                .andExpect(jsonPath("$.name", is("subfolder")))
                .andExpect(jsonPath("$.path", is("/")))
                .andExpect(jsonPath("$.completePath", is("/subfolder")))
                .andExpect(jsonPath("$.parentId", is(ROOT_FOLDER_ID)))
                .andExpect(jsonPath("$.createdByUserId", is(CURRENT_USER_ID.toString())));
    }

    @Test
    @DisplayName("create : Creation with a blank name returns 400")
    void create_shouldReturn400_whenNameIsBlank() throws Exception {
        // Given
        FolderRequest request = new FolderRequest("", "/", null);

        // When & Then
        mockMvc.perform(post(FOLDERS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("FOLDER_PATH_OR_NAME_NULL")));
    }

    @Test
    @DisplayName("create : Creation under unknown parent returns 404")
    void create_shouldReturn404_whenParentPathNotFound() throws Exception {
        // Given
        FolderRequest request = new FolderRequest("subfolder", "/missing-parent", null);

        // When & Then
        mockMvc.perform(post(FOLDERS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("create : Duplicate path creation returns 400")
    void create_shouldReturn400_whenPathAlreadyExists() throws Exception {
        // Given
        FolderRequest request = new FolderRequest("subfolder", "/", null);
        mockMvc.perform(post(FOLDERS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated());

        // When & Then
        mockMvc.perform(post(FOLDERS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("FOLDER_PATH_EXISTS")));
    }

    @Test
    @DisplayName("create : Creation with unwritable group returns 400")
    void create_shouldReturn400_whenGroupAccessDenied() throws Exception {
        // Given
        FolderRequest request = new FolderRequest("subfolder", "/", List.of(UUID.randomUUID()));

        // When & Then
        mockMvc.perform(post(FOLDERS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("FOLDER_GROUP_ACCESS_DENIED")));
    }

    @Test
    @DisplayName("create : Creation with writable group keeps it")
    void create_shouldCreateFolder_whenGroupAccessGranted() throws Exception {
        // Given: the "root" group seeded by init-reference-data.sql, so the folder_group FK
        // constraint resolves to a real row.
        when(referenceDataRepository.hasGroupWriteAccess(any())).thenReturn(true);
        UUID groupId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        FolderRequest request = new FolderRequest("subfolder", "/", List.of(groupId));

        // When & Then
        mockMvc.perform(post(FOLDERS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.groupIds", hasItem(groupId.toString())));
    }

    @Test
    void listAll_shouldReturnFolders() throws Exception {
        // When & Then
        mockMvc.perform(get(FOLDERS_PATH))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(greaterThanOrEqualTo(1))))
                .andExpect(jsonPath("$[0].id", notNullValue()));
    }

    @Test
    @DisplayName("getMyDefaultFolder : Personal folder is named after the user")
    void getMyDefaultFolder_shouldCreateAndReturnUserFolder() throws Exception {
        // When & Then
        mockMvc.perform(post(FOLDERS_PATH + "/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name", is(CURRENT_USER_ID.toString())))
                .andExpect(jsonPath("$.completePath", is("/Users/" + CURRENT_USER_ID)));
    }

    @Test
    void getMyDefaultFolder_shouldReturnSameFolder_whenCalledTwice() throws Exception {
        // Given
        String firstResponse = mockMvc.perform(post(FOLDERS_PATH + "/me"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        // When
        String secondResponse = mockMvc.perform(post(FOLDERS_PATH + "/me"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        // Then
        String firstFolderId = objectMapper.readTree(firstResponse).get("id").asText();
        String secondFolderId = objectMapper.readTree(secondResponse).get("id").asText();
        assertThat(secondFolderId).isEqualTo(firstFolderId);
    }

    @Test
    @DisplayName("getById : Folder is read by id")
    void getById_shouldReturnFolder_whenExists() throws Exception {
        // When & Then
        mockMvc.perform(get(FOLDERS_PATH + "/" + ROOT_FOLDER_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(ROOT_FOLDER_ID)))
                .andExpect(jsonPath("$.name", is("")))
                .andExpect(jsonPath("$.path", is("/")));
    }

    @Test
    void getById_shouldReturn404_whenNotExists() throws Exception {
        // Given
        String nonExistentId = UUID.randomUUID().toString();

        // When & Then
        mockMvc.perform(get(FOLDERS_PATH + "/" + nonExistentId))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("findAllChildren : Direct children are listed")
    void findAllChildren_shouldReturnDirectChildren() throws Exception {
        // Given
        FolderRequest childRequest = new FolderRequest("child", "/", null);

        // Pre-Checks
        mockMvc.perform(get(FOLDERS_PATH + "/" + ROOT_FOLDER_ID + "/children"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        mockMvc.perform(post(FOLDERS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(childRequest)))
                .andExpect(status().isCreated());

        // When & Then
        mockMvc.perform(get(FOLDERS_PATH + "/" + ROOT_FOLDER_ID + "/children"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].name", is("child")));
    }

    @Test
    void findAllChildren_shouldReturnEmptyList_whenNoChildren() throws Exception {
        // When & Then
        mockMvc.perform(get(FOLDERS_PATH + "/" + ROOT_FOLDER_ID + "/children"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void findAllChildren_shouldReturn404_whenParentNotExists() throws Exception {
        // Given
        String nonExistentId = UUID.randomUUID().toString();

        // When & Then
        mockMvc.perform(get(FOLDERS_PATH + "/" + nonExistentId + "/children"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("update : Folder is renamed")
    void update_shouldUpdateFolder_whenValidRequest() throws Exception {
        // Given
        FolderRequest createRequest = new FolderRequest("subfolder", "/", null);
        String response = mockMvc.perform(post(FOLDERS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createRequest)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String folderId = objectMapper.readTree(response).get("id").asText();

        FolderRequest updateRequest = new FolderRequest("renamed-subfolder", "/", null);

        // When & Then
        mockMvc.perform(put(FOLDERS_PATH + "/" + folderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name", is("renamed-subfolder")))
                .andExpect(jsonPath("$.completePath", is("/renamed-subfolder")));
    }

    @Test
    @DisplayName("update : Rename relocates descendants only")
    void update_shouldRelocateDescendantsOnly_whenRenamed() throws Exception {
        // Given: a sibling whose name starts like the renamed folder
        String docsId = createFolder("docs", "/");
        String childId = createFolder("child", "/docs");
        String grandchildId = createFolder("grandchild", "/docs/child");
        String siblingId = createFolder("docs-archive", "/");

        // Pre-Checks
        assertCompletePath(childId, "/docs/child");
        assertCompletePath(grandchildId, "/docs/child/grandchild");
        assertCompletePath(siblingId, "/docs-archive");

        // When
        mockMvc.perform(put(FOLDERS_PATH + "/" + docsId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new FolderRequest("renamed", "/", null))))
                .andExpect(status().isOk());

        // Then
        assertCompletePath(childId, "/renamed/child");
        assertCompletePath(grandchildId, "/renamed/child/grandchild");
        assertCompletePath(siblingId, "/docs-archive");
    }

    private void assertCompletePath(String folderId, String expected) throws Exception {
        mockMvc.perform(get(FOLDERS_PATH + "/" + folderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.completePath", is(expected)));
    }

    @Test
    @DisplayName("update : Update with a blank name returns 400")
    void update_shouldReturn400_whenNameIsBlank() throws Exception {
        // Given
        FolderRequest updateRequest = new FolderRequest("", "/", null);

        // When & Then
        mockMvc.perform(put(FOLDERS_PATH + "/" + ROOT_FOLDER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateRequest)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("FOLDER_PATH_OR_NAME_NULL")));
    }

    @Test
    @DisplayName("update : Updating a missing folder returns 404")
    void update_shouldReturn404_whenFolderNotExists() throws Exception {
        // Given
        String nonExistentId = UUID.randomUUID().toString();
        FolderRequest updateRequest = new FolderRequest("new-name", "/", null);

        // When & Then
        mockMvc.perform(put(FOLDERS_PATH + "/" + nonExistentId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateRequest)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("update : Update onto an existing path returns 400")
    void update_shouldReturn400_whenPathAlreadyExists() throws Exception {
        // Given
        FolderRequest firstRequest = new FolderRequest("first-folder", "/", null);
        mockMvc.perform(post(FOLDERS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(firstRequest)))
                .andExpect(status().isCreated());

        FolderRequest secondRequest = new FolderRequest("second-folder", "/", null);
        String response = mockMvc.perform(post(FOLDERS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(secondRequest)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String secondFolderId = objectMapper.readTree(response).get("id").asText();

        FolderRequest conflictingUpdate = new FolderRequest("first-folder", "/", null);

        // When & Then
        mockMvc.perform(put(FOLDERS_PATH + "/" + secondFolderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(conflictingUpdate)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("FOLDER_PATH_EXISTS")));
    }

    @Test
    @DisplayName("delete : Deleted folder is no longer found")
    void delete_shouldDeleteFolder_whenExists() throws Exception {
        // Given
        FolderRequest createRequest = new FolderRequest("to-delete", "/", null);
        String response = mockMvc.perform(post(FOLDERS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createRequest)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String folderId = objectMapper.readTree(response).get("id").asText();

        // Pre-Checks
        mockMvc.perform(get(FOLDERS_PATH + "/" + folderId))
                .andExpect(status().isOk());

        // When & Then
        mockMvc.perform(delete(FOLDERS_PATH + "/" + folderId))
                .andExpect(status().isOk());

        mockMvc.perform(get(FOLDERS_PATH + "/" + folderId))
                .andExpect(status().isNotFound());
    }

    @Test
    void delete_shouldReturn404_whenNotExists() throws Exception {
        // Given
        String nonExistentId = UUID.randomUUID().toString();

        // When & Then
        mockMvc.perform(delete(FOLDERS_PATH + "/" + nonExistentId))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("delete : Folder deletion removes its resources")
    void delete_shouldCascadeDeleteResources_whenFolderContainsResources() throws Exception {
        // Given: a folder containing a vectorized resource
        FolderRequest folderRequest = new FolderRequest("folder-with-resource", "/", null);
        String folderResponse = mockMvc.perform(post(FOLDERS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(folderRequest)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String folderId = objectMapper.readTree(folderResponse).get("id").asText();

        CreateResourceRequest resourceRequest = new CreateResourceRequest(
                "resource-in-folder", "Some content.", null, "TEXT", null, UUID.fromString(folderId));
        String resourceResponse = mockMvc.perform(post(RESOURCES_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(resourceRequest)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String resourceId = objectMapper.readTree(resourceResponse).get("id").asText();

        // Pre-Checks
        mockMvc.perform(get(FOLDERS_PATH + "/" + folderId)).andExpect(status().isOk());
        mockMvc.perform(get(RESOURCES_PATH + "/" + resourceId)).andExpect(status().isOk());

        // When: the folder is deleted
        mockMvc.perform(delete(FOLDERS_PATH + "/" + folderId))
                .andExpect(status().isOk());

        // Then: the resource inside it is gone too (DB-level ON DELETE CASCADE on folder_id)
        mockMvc.perform(get(RESOURCES_PATH + "/" + resourceId))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("delete : Folder deletion cascades to the subtree")
    void delete_shouldCascadeDeleteSubfoldersAndTheirResources() throws Exception {
        // Given: /parent-to-delete/child/grandchild, with a resource in the deepest folder
        String parentId = createFolder("parent-to-delete", "/");
        String childId = createFolder("child", "/parent-to-delete");
        String grandchildId = createFolder("grandchild", "/parent-to-delete/child");
        CreateResourceRequest resourceRequest = new CreateResourceRequest(
                "deep-resource", "Some content.", null, "TEXT", null, UUID.fromString(grandchildId));
        String resourceResponse = mockMvc.perform(post(RESOURCES_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(resourceRequest)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String resourceId = objectMapper.readTree(resourceResponse).get("id").asText();

        // Pre-Checks
        mockMvc.perform(get(FOLDERS_PATH + "/" + childId)).andExpect(status().isOk());
        mockMvc.perform(get(FOLDERS_PATH + "/" + grandchildId)).andExpect(status().isOk());
        mockMvc.perform(get(RESOURCES_PATH + "/" + resourceId)).andExpect(status().isOk());

        // When
        mockMvc.perform(delete(FOLDERS_PATH + "/" + parentId))
                .andExpect(status().isOk());

        // Then
        mockMvc.perform(get(FOLDERS_PATH + "/" + childId)).andExpect(status().isNotFound());
        mockMvc.perform(get(FOLDERS_PATH + "/" + grandchildId)).andExpect(status().isNotFound());
        mockMvc.perform(get(RESOURCES_PATH + "/" + resourceId)).andExpect(status().isNotFound());
    }

    private String createFolder(String name, String path) throws Exception {
        String response = mockMvc.perform(post(FOLDERS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new FolderRequest(name, path, null))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).get("id").asText();
    }

    @Test
    @DisplayName("delete : Cascaded resources leave search results")
    void delete_thenSemanticSearch_shouldNotReturnCascadedResource() throws Exception {
        // Given: a folder containing a vectorized resource
        FolderRequest folderRequest = new FolderRequest("folder-with-searchable-resource", "/", null);
        String folderResponse = mockMvc.perform(post(FOLDERS_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(folderRequest)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String folderId = objectMapper.readTree(folderResponse).get("id").asText();

        CreateResourceRequest resourceRequest = new CreateResourceRequest(
                "resource-to-be-cascaded", "Unique cascaded content about volcanoes.", null, "TEXT", null,
                UUID.fromString(folderId));
        String resourceResponse = mockMvc.perform(post(RESOURCES_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(resourceRequest)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String resourceId = objectMapper.readTree(resourceResponse).get("id").asText();

        // Pre-Checks: the vectors are searchable while the folder is still there
        SearchRequest searchRequest = new SearchRequest("volcanoes", 10, null, null);
        mockMvc.perform(post("/api/v1/search/semantic")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(searchRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.resource_id=='" + resourceId + "')]", hasSize(1)));

        // When: the folder is deleted, then immediately searched within the same request cycle
        mockMvc.perform(delete(FOLDERS_PATH + "/" + folderId))
                .andExpect(status().isOk());

        // Then: semantic search — a raw-JDBC read, unlike GET /resources/{id} — must no longer see
        // the cascaded resource's vectors, not a stale row left over from before the cascade fired
        mockMvc.perform(post("/api/v1/search/semantic")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(searchRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.resource_id=='" + resourceId + "')]", hasSize(0)));
    }
}
