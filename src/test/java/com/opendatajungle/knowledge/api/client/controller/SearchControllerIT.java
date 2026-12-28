package com.opendatajungle.knowledge.api.client.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.opendatajungle.knowledge.api.client.dto.SearchRequest;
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
import com.opendatajungle.knowledge.api.infra.repository.ReferenceDataRepository;

import java.util.UUID;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.hamcrest.Matchers.notNullValue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@Import(TestcontainersConfiguration.class)
class SearchControllerIT {
    public static final String SEARCH_SEMANTIC_PATH = "/api/v1/search/semantic";

    @Autowired
    private MockMvc mockMvc;

    private ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private TestDataLoader testDataLoader;

    @MockitoBean
    private EmbeddingModel embeddingModel;

    @MockitoBean
    private ReferenceDataRepository referenceDataRepository;

    @BeforeEach
    void setUp() {
        when(referenceDataRepository.getCurrentUserId())
                .thenReturn(UUID.fromString("00000000-0000-0000-0000-000000000001"));

        testDataLoader.cleanDatabase();
        testDataLoader.loadTestDefaultData();

        when(embeddingModel.embed(anyString())).thenReturn(testDataLoader.createDefaultEmbeddingFloatVector());
    }

    @Test
    void searchSemantic_shouldReturnResults_fromDatabase() throws Exception {
        // Given
        SearchRequest request = new SearchRequest("java programming", 5, null, null);

        // When & Then
        mockMvc.perform(post(SEARCH_SEMANTIC_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(greaterThan(0))))
                .andExpect(jsonPath("$[0].vector_id", notNullValue()))
                .andExpect(jsonPath("$[0].content", notNullValue()))
                .andExpect(jsonPath("$[0].resource_id", is("550e8400-e29b-41d4-a716-446655440000")))
                .andExpect(jsonPath("$[0].resource_name", is("test")))
                .andExpect(jsonPath("$[0].content_type", is("text/plain")))
                .andExpect(jsonPath("$[0].metadata", notNullValue()))
                .andExpect(jsonPath("$[0].created_at", notNullValue()))
                .andExpect(jsonPath("$[0].updated_at", notNullValue()))
                .andExpect(jsonPath("$[0].similarity_score", notNullValue()))
                .andExpect(jsonPath("$[0].similarity_score", greaterThanOrEqualTo(0.0)));
    }

    @Test
    void searchSemantic_shouldRespectLimit() throws Exception {
        // Given
        SearchRequest request = new SearchRequest("test query", 2, null, null);

        // When & Then
        mockMvc.perform(post(SEARCH_SEMANTIC_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(lessThanOrEqualTo(2))));
    }

    @Test
    @DisplayName("searchSemantic : Empty database yields no search results")
    void searchSemantic_shouldReturnEmptyList_whenNoDataInDatabase() throws Exception {
        // Given
        SearchRequest request = new SearchRequest("nonexistent query", 10, null, null);

        // Pre-Checks: the loaded fixtures do answer that same query
        mockMvc.perform(post(SEARCH_SEMANTIC_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(greaterThan(0))));

        testDataLoader.cleanDatabase();

        // When & Then
        mockMvc.perform(post(SEARCH_SEMANTIC_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void searchSemantic_shouldUseDefaultLimit() throws Exception {
        // Given
        String requestJson = "{\"query\":\"test query\"}";

        // When & Then
        mockMvc.perform(post(SEARCH_SEMANTIC_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(4)));
    }
}
