package com.opendatajungle.knowledge.api.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.opendatajungle.commons.business.exception.AccessDeniedException;
import com.opendatajungle.knowledge.api.client.dto.CreateResourceRequest;
import com.opendatajungle.knowledge.api.client.dto.FolderRequest;
import com.opendatajungle.knowledge.api.client.dto.SearchRequest;
import com.opendatajungle.knowledge.api.infra.repository.ReferenceDataRepository;
import com.opendatajungle.knowledge.api.testconfig.TestDataLoader;
import com.opendatajungle.knowledge.api.testconfig.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Runs under the "security-it" profile (neither "test" nor "local"), which activates the real
 * {@code SecurityConfiguration} (real {@code @EnableMethodSecurity}, real {@code @PreAuthorize}
 * scope checks) instead of the {@code WithoutSecurityConfiguration} bypass used by every other
 * *IT test. {@link JwtDecoder} is mocked purely to stop Spring Boot from resolving a real OIDC
 * issuer at context startup; {@link SecurityMockMvcRequestPostProcessors#jwt()} injects a fully
 * formed principal per request without ever calling that decoder, so no signature/Keycloak is
 * involved while {@code @PreAuthorize} is genuinely evaluated.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("security-it")
@Import(TestcontainersConfiguration.class)
abstract class AccessControlTestBase {
    static final String RESOURCES_PATH = "/api/v1/resources";
    static final String FOLDERS_PATH = "/api/v1/folders";
    static final String SEARCH_PATH = "/api/v1/search/semantic";

    static final String[] ALL_SCOPES = {
            "folders.read", "folders.write", "folders.delete",
            "resources.read", "resources.write", "resources.delete",
            "search.semantic"
    };

    static final UUID ALICE_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    static final UUID BOB_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    static final UUID ROOT_GROUP_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    static final String ROOT_FOLDER_ID = "00000000-0000-0000-0000-000000000001";
    static final UUID TEAM_GROUP_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    static final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    MockMvc mockMvc;

    @Autowired
    TestDataLoader testDataLoader;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @MockitoBean
    JwtDecoder jwtDecoder;

    @MockitoBean
    EmbeddingModel embeddingModel;

    @MockitoBean
    ReferenceDataRepository referenceDataRepository;

    @BeforeEach
    void setUp() {
        testDataLoader.cleanDatabase();
        cleanReferenceData();

        when(embeddingModel.embed(anyString())).thenReturn(testDataLoader.createDefaultEmbeddingFloatVector());
        when(embeddingModel.embed(anyList(), any(), any()))
                .thenAnswer(invocation -> invocation.<List<?>>getArgument(0).stream()
                        .map(_ -> testDataLoader.createDefaultEmbeddingFloatVector())
                        .toList());

        // The external reference-data service answers from the same memberships as the SQL filters.
        when(referenceDataRepository.getCurrentUserId()).thenAnswer(_ -> currentUserId());
        when(referenceDataRepository.getGroupWriteAccess()).thenAnswer(_ -> writableGroupIds());
        when(referenceDataRepository.hasGroupWriteAccess(any()))
                .thenAnswer(invocation -> writableGroupIds().containsAll(invocation.<List<UUID>>getArgument(0)));

        // Alice is the seeded user, admin of the root group. Bob belongs to no group yet.
        jdbcTemplate.update("""
                INSERT INTO reference_data.users (id, username, auth_id, auth_iss)
                VALUES (?, 'bob', 'bob', 'https://localhost/idp')
                """, BOB_ID);
        jdbcTemplate.update("INSERT INTO reference_data.groups (id, name) VALUES (?, 'team')", TEAM_GROUP_ID);
        joinGroup(TEAM_GROUP_ID, ALICE_ID, true, true);
    }

    void assertCanRead(RequestPostProcessor user, String folderId, String resourceId) throws Exception {
        mockMvc.perform(get(FOLDERS_PATH + "/" + folderId).with(user)).andExpect(status().isOk());
        mockMvc.perform(get(RESOURCES_PATH + "/" + resourceId).with(user)).andExpect(status().isOk());
        mockMvc.perform(get(RESOURCES_PATH + "/" + resourceId + "/content").with(user)).andExpect(status().isOk());

        assertThat(idsVisibleTo(user, folderId, resourceId)).allSatisfy(ids -> assertThat(ids).containsAnyOf(folderId, resourceId));
    }

    void assertCannotRead(RequestPostProcessor user, String folderId, String resourceId) throws Exception {
        // 404 rather than 403: the existence of the folder must not be disclosed
        mockMvc.perform(get(FOLDERS_PATH + "/" + folderId).with(user)).andExpect(status().isNotFound());
        mockMvc.perform(get(FOLDERS_PATH + "/" + folderId + "/children").with(user)).andExpect(status().isNotFound());
        mockMvc.perform(get(RESOURCES_PATH + "/" + resourceId).with(user)).andExpect(status().isNotFound());
        mockMvc.perform(get(RESOURCES_PATH + "/" + resourceId + "/content").with(user)).andExpect(status().isNotFound());

        assertThat(idsVisibleTo(user, folderId, resourceId)).allSatisfy(ids -> assertThat(ids).doesNotContain(folderId, resourceId));
    }

    /**
     * The ids returned by each listing and search endpoint, which all filter on their own.
     */
    List<List<String>> idsVisibleTo(RequestPostProcessor user, String folderId, String resourceId) throws Exception {
        String name = jdbcTemplate.queryForObject("SELECT name FROM knowledge.resource WHERE id = ?::uuid", String.class, resourceId);
        SearchRequest search = new SearchRequest("content", 10, null, null);
        SearchRequest targetedSearch = new SearchRequest("content", 10, null, List.of(UUID.fromString(resourceId)));

        return List.of(
                idsIn(get(FOLDERS_PATH).with(user), "id"),
                idsIn(get(RESOURCES_PATH).with(user), "id"),
                idsIn(get(RESOURCES_PATH + "/status/VECTORIZED").with(user), "id"),
                idsIn(get(RESOURCES_PATH + "/search").param("name", name).with(user), "id"),
                idsIn(get(RESOURCES_PATH + "/search").param("path", completePathOf(folderId)).with(user), "id"),
                idsIn(json(post(SEARCH_PATH), search).with(user), "resource_id"),
                idsIn(json(post(SEARCH_PATH), targetedSearch).with(user), "resource_id"));
    }

    void assertCannotWrite(RequestPostProcessor user, String folderId, String resourceId) throws Exception {
        String completePath = completePathOf(folderId);

        updateFolder(user, folderId, "hijacked", "/").andExpect(status().isNotFound());
        mockMvc.perform(delete(FOLDERS_PATH + "/" + folderId).with(user)).andExpect(status().isNotFound());
        requestFolder(user, "intruder", completePath).andExpect(status().isNotFound());

        requestResource(user, "intruder", folderId).andExpect(status().isNotFound());
        renameResource(user, resourceId).andExpect(status().isNotFound());
        mockMvc.perform(post(RESOURCES_PATH + "/" + resourceId + "/reprocess").with(user)).andExpect(status().isNotFound());
        mockMvc.perform(delete(RESOURCES_PATH + "/" + resourceId).with(user)).andExpect(status().isNotFound());

        assertThat(completePathOf(folderId)).isEqualTo(completePath);
    }

    static void assertRejected(ResultActions result, String expectedCode) throws Exception {
        result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is(expectedCode)));
    }

    String openPersonalFolder(RequestPostProcessor user) throws Exception {
        return idOf(mockMvc.perform(post(FOLDERS_PATH + "/me").with(user)).andExpect(status().isOk()));
    }

    String createFolder(RequestPostProcessor user, String name, String path, UUID... groupIds) throws Exception {
        return idOf(requestFolder(user, name, path, groupIds).andExpect(status().isCreated()));
    }

    ResultActions requestFolder(RequestPostProcessor user, String name, String path, UUID... groupIds) throws Exception {
        return mockMvc.perform(json(post(FOLDERS_PATH), new FolderRequest(name, path, List.of(groupIds))).with(user));
    }

    ResultActions updateFolder(RequestPostProcessor user, String folderId, String name, String path, UUID... groupIds) throws Exception {
        return mockMvc.perform(json(put(FOLDERS_PATH + "/" + folderId), new FolderRequest(name, path, List.of(groupIds))).with(user));
    }

    String createResource(RequestPostProcessor user, String name, String folderId) throws Exception {
        return idOf(requestResource(user, name, folderId).andExpect(status().isCreated()));
    }

    ResultActions requestResource(RequestPostProcessor user, String name, String folderId) throws Exception {
        return mockMvc.perform(json(post(RESOURCES_PATH), resourceRequest(name, folderId)).with(user));
    }

    ResultActions renameResource(RequestPostProcessor user, String resourceId) throws Exception {
        return mockMvc.perform(json(patch(RESOURCES_PATH + "/" + resourceId), "{\"name\": \"renamed\"}").with(user));
    }

    static CreateResourceRequest resourceRequest(String name, String folderId) {
        return new CreateResourceRequest(name, "Content of " + name, null, "TEXT", null,
                folderId == null ? null : UUID.fromString(folderId));
    }

    static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, Object body) {
        try {
            return request.contentType(MediaType.APPLICATION_JSON)
                    .content(body instanceof String json ? json : objectMapper.writeValueAsString(body));
        } catch (Exception e) {
            throw new IllegalArgumentException(e);
        }
    }

    static String idOf(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString()).get("id").asText();
    }

    List<String> idsIn(RequestBuilder request, String field) throws Exception {
        String body = mockMvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).findValuesAsText(field);
    }

    static RequestPostProcessor alice() {
        return user("alice", ALL_SCOPES);
    }

    static RequestPostProcessor bob() {
        return user("bob", ALL_SCOPES);
    }

    static RequestPostProcessor user(String username, String... scopes) {
        return jwt()
                .jwt(token -> token
                        .claim("preferred_username", username)
                        .subject(username)
                        .issuer("https://localhost/idp"))
                .authorities(Stream.of(scopes).map(SimpleGrantedAuthority::new).toArray(SimpleGrantedAuthority[]::new));
    }

    static UUID currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        String username = ((Jwt) authentication.getPrincipal()).getClaimAsString("preferred_username");
        return switch (username) {
            case "alice" -> ALICE_ID;
            case "bob" -> BOB_ID;
            default -> throw new AccessDeniedException("No reference-data user for " + username);
        };
    }

    List<UUID> writableGroupIds() {
        return jdbcTemplate.queryForList("""
                SELECT gu.group_id
                FROM reference_data.group_users gu
                INNER JOIN reference_data.permissions p ON gu.permission_id = p.id
                WHERE gu.user_id = ? AND (p.can_write OR p.is_admin)
                """, UUID.class, currentUserId());
    }

    /**
     * Removes everything the tests write into reference-data, keeping what the migrations seeded: the alice user,
     * the root group, its two permissions and the membership binding them. Without this a second test would
     * collide on {@code users_pkey}, as no surrounding transaction isolates them.
     */
    void cleanReferenceData() {
        jdbcTemplate.update("DELETE FROM reference_data.group_users WHERE NOT (group_id = ? AND user_id = ?)",
                ROOT_GROUP_ID, ALICE_ID);
        jdbcTemplate.update("DELETE FROM reference_data.permissions WHERE name LIKE 'permission-%'");
        jdbcTemplate.update("DELETE FROM reference_data.groups WHERE id = ?", TEAM_GROUP_ID);
        jdbcTemplate.update("DELETE FROM reference_data.users WHERE id = ?", BOB_ID);
    }

    void joinGroup(UUID groupId, UUID userId, boolean canRead, boolean canWrite) {
        UUID permissionId = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO reference_data.permissions (id, name, can_read, can_write) VALUES (?, ?, ?, ?)",
                permissionId, "permission-" + permissionId, canRead, canWrite);
        jdbcTemplate.update("INSERT INTO reference_data.group_users (group_id, user_id, permission_id) VALUES (?, ?, ?)",
                groupId, userId, permissionId);
    }

    List<UUID> groupIdsOf(UUID userId) {
        return jdbcTemplate.queryForList(
                "SELECT group_id FROM reference_data.group_users WHERE user_id = ?", UUID.class, userId);
    }

    String completePathOf(String folderId) {
        return jdbcTemplate.queryForObject(
                "SELECT complete_path FROM knowledge.folder WHERE id = ?::uuid", String.class, folderId);
    }

    List<UUID> groupsOf(String folderId) {
        return jdbcTemplate.queryForList(
                "SELECT group_id FROM knowledge.folder_group WHERE folder_id = ?::uuid", UUID.class, folderId);
    }

    List<String> childNamesOf(String folderId) {
        return jdbcTemplate.queryForList(
                "SELECT name FROM knowledge.folder WHERE parent_id = ?::uuid", String.class, folderId);
    }

    List<String> resourceNamesIn(String folderId) {
        return jdbcTemplate.queryForList(
                "SELECT name FROM knowledge.resource WHERE folder_id = ?::uuid", String.class, folderId);
    }

    int rowCountOf(String table, String id) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM knowledge." + table + " WHERE id = ?::uuid", Integer.class, id);
    }

    UUID creatorOf(String table, String id) {
        return jdbcTemplate.queryForObject(
                "SELECT created_by_user_id FROM knowledge." + table + " WHERE id = ?::uuid", UUID.class, id);
    }
}
