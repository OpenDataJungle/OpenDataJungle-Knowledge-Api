package com.opendatajungle.knowledge.api.testconfig;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.opendatajungle.knowledge.api.business.model.Folder;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

@Component
public class TestDataLoader {
    public static final int EMBEDDING_DIMENSIONS = 1536;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final JdbcTemplate jdbcTemplate;

    public TestDataLoader(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void loadTestData(String resourcesFileName, String vectorsFileName) {
        try {
            JsonNode resourcesData = objectMapper.readTree(new ClassPathResource(resourcesFileName).getInputStream());

            for (JsonNode resource : resourcesData) {
                insertResource(resource);
            }

            JsonNode vectorsData = objectMapper.readTree(new ClassPathResource(vectorsFileName).getInputStream());
            String embeddingVector = createDefaultEmbeddingStringVector();
            for (JsonNode vector : vectorsData) {
                insertVector(vector, embeddingVector);
            }
        } catch (IOException e) {
            throw new RuntimeException("Failed to load test data from JSON files: " + resourcesFileName + ", " + vectorsFileName, e);
        }
    }

    public void loadTestDefaultData() {
        loadTestData("test-data/test-resources.json", "test-data/test-vectors.json");
    }

    public void cleanDatabase() {
        jdbcTemplate.execute("DELETE FROM knowledge.vector_store");
        jdbcTemplate.execute("DELETE FROM knowledge.resource");
        jdbcTemplate.update("DELETE FROM knowledge.folder WHERE complete_path NOT IN (?, ?)",
                Folder.ROOT_PATH, Folder.PERSONAL_FOLDERS_PATH);
    }

    private void insertResource(JsonNode resource) {
        String resourceSql = """
                INSERT INTO knowledge.resource (id, name, content, content_type, status, metadata, source_type, source_name,
                                                folder_id, created_by_user_id, created_at, updated_at)
                VALUES (?::uuid, ?, ?, ?, ?, ?::json, ?, ?, ?, ?, NOW(), NOW())
                """;

        UUID ownerId = UUID.fromString(resource.get("createdByUserId").asText());

        jdbcTemplate.update(resourceSql,
                resource.get("id").asText(),
                resource.get("name").asText(),
                resource.get("content").asText(),
                resource.get("contentType").asText(),
                resource.get("status").asText(),
                resource.get("metadata").asText(),
                textOrNull(resource, "sourceType"),
                textOrNull(resource, "sourceName"),
                ensurePersonalFolder(ownerId),
                ownerId);
    }

    /**
     * A resource is only ever reachable through its folder, so seeded resources go into their
     * owner's personal folder -- the one folder its creator reaches without group membership.
     */
    private UUID ensurePersonalFolder(UUID ownerId) {
        String completePath = Folder.personalPathOf(ownerId);

        List<UUID> existing = jdbcTemplate.queryForList(
                "SELECT id FROM knowledge.folder WHERE complete_path = ?", UUID.class, completePath);
        if (!existing.isEmpty()) {
            return existing.getFirst();
        }

        UUID folderId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO knowledge.folder (id, name, path, complete_path, parent_id, created_by_user_id)
                VALUES (?, ?, ?, ?, (SELECT id FROM knowledge.folder WHERE complete_path = ?), ?)
                """,
                folderId,
                ownerId.toString(),
                Folder.PERSONAL_FOLDERS_PATH,
                completePath,
                Folder.PERSONAL_FOLDERS_PATH,
                ownerId);
        return folderId;
    }

    private static String textOrNull(JsonNode node, String field) {
        return node.has(field) && !node.get(field).isNull() ? node.get(field).asText() : null;
    }

    private void insertVector(JsonNode vector, String embeddingVector) {
        String sql = """
                INSERT INTO knowledge.vector_store (id, content, metadata, embedding)
                VALUES (?, ?, ?::jsonb, ?::vector)
                """;

        jdbcTemplate.update(sql,
                vector.get("id").asText(),
                vector.get("content").asText(),
                vector.get("metadata").asText(),
                embeddingVector);
    }

    public String createDefaultEmbeddingStringVector() {
        StringBuilder vectorStr = new StringBuilder("[");
        for (int i = 0; i < EMBEDDING_DIMENSIONS; i++) {
            if (i > 0) vectorStr.append(",");
            vectorStr.append(0.1f + (i * 0.001f));
        }
        vectorStr.append("]");
        return vectorStr.toString();
    }

    public float[] createDefaultEmbeddingFloatVector() {
        float[] mockEmbedding = new float[EMBEDDING_DIMENSIONS];
        for (int i = 0; i < mockEmbedding.length; i++) {
            mockEmbedding[i] = 0.1f + (i * 0.001f);
        }
        return mockEmbedding;
    }
}



