package com.opendatajungle.knowledge.api.client.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.opendatajungle.commons.business.exception.AccessDeniedException;
import com.opendatajungle.knowledge.api.business.exception.ReferenceDataUnavailableException;
import com.opendatajungle.knowledge.api.business.model.Folder;
import com.opendatajungle.knowledge.api.client.dto.CreateResourceRequest;
import com.opendatajungle.knowledge.api.client.dto.FolderRequest;
import com.opendatajungle.knowledge.api.client.dto.SearchRequest;
import com.opendatajungle.knowledge.api.infra.repository.ReferenceDataRepository;
import com.opendatajungle.knowledge.api.testconfig.TestDataLoader;
import com.opendatajungle.knowledge.api.testconfig.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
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
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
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
class SecurityAccessControlIT {
    private static final String RESOURCES_PATH = "/api/v1/resources";
    private static final String FOLDERS_PATH = "/api/v1/folders";
    private static final String SEARCH_PATH = "/api/v1/search/semantic";
    private static final String[] ALL_SCOPES = {
            "folders.read", "folders.write", "folders.delete",
            "resources.read", "resources.write", "resources.delete",
            "search.semantic"
    };

    private static final UUID ALICE_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID BOB_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID ROOT_GROUP_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final String ROOT_FOLDER_ID = "00000000-0000-0000-0000-000000000001";
    private static final String PERSONAL_NAMESPACE_FOLDER_ID = "00000000-0000-0000-0000-000000000002";
    private static final UUID TEAM_GROUP_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private static final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TestDataLoader testDataLoader;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private EmbeddingModel embeddingModel;

    @MockitoBean
    private ReferenceDataRepository referenceDataRepository;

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
        joinTeam(ALICE_ID, true, true);
    }

    // ---- Scope enforcement (@PreAuthorize) ----

    static Stream<Arguments> endpoints() {
        String folder = FOLDERS_PATH + "/" + UUID.randomUUID();
        String resource = RESOURCES_PATH + "/" + UUID.randomUUID();
        FolderRequest folderRequest = new FolderRequest("docs", "/", null);

        return Stream.of(
                arguments("GET /folders", "folders.read", get(FOLDERS_PATH)),
                arguments("GET /folders/{id}", "folders.read", get(folder)),
                arguments("GET /folders/{id}/children", "folders.read", get(folder + "/children")),
                // Deliberately folders.read though it can write: see the javadoc of FolderController.getMyDefaultFolder.
                // The only write is the lazy creation of the caller's own, empty personal folder.
                arguments("POST /folders/me", "folders.read", post(FOLDERS_PATH + "/me")),
                arguments("POST /folders", "folders.write", json(post(FOLDERS_PATH), folderRequest)),
                arguments("PUT /folders/{id}", "folders.write", json(put(folder), folderRequest)),
                arguments("DELETE /folders/{id}", "folders.delete", delete(folder)),
                arguments("GET /resources", "resources.read", get(RESOURCES_PATH)),
                arguments("GET /resources/{id}", "resources.read", get(resource)),
                arguments("GET /resources/{id}/content", "resources.read", get(resource + "/content")),
                arguments("GET /resources/search", "resources.read", get(RESOURCES_PATH + "/search").param("name", "doc")),
                arguments("GET /resources/status/{status}", "resources.read", get(RESOURCES_PATH + "/status/VECTORIZED")),
                arguments("POST /resources", "resources.write", json(post(RESOURCES_PATH), resourceRequest("doc", null))),
                arguments("POST /resources/upload", "resources.write",
                        multipart(RESOURCES_PATH + "/upload").file("file", "content".getBytes()).param("name", "doc")),
                arguments("POST /resources/{id}/reprocess", "resources.write", post(resource + "/reprocess")),
                arguments("PATCH /resources/{id}", "resources.write", json(patch(resource), "{\"name\": \"doc\"}")),
                arguments("DELETE /resources/{id}", "resources.delete", delete(resource)),
                arguments("POST /search/semantic", "search.semantic", json(post(SEARCH_PATH), "{\"query\": \"doc\"}")));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("Unauthenticated call returns 401")
    @MethodSource("endpoints")
    void endpoint_shouldReturn401_whenUnauthenticated(String endpoint, String scope, RequestBuilder request) throws Exception {
        mockMvc.perform(request).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("Missing scope returns 403")
    @MethodSource("endpoints")
    void endpoint_shouldReturn403_whenOnlyItsScopeIsMissing(String endpoint, String scope,
                                                            AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        String[] otherScopes = Stream.of(ALL_SCOPES).filter(other -> !other.equals(scope)).toArray(String[]::new);

        mockMvc.perform(request.with(user("alice", otherScopes))).andExpect(status().isForbidden());
    }

    /**
     * Each endpoint accepts its own scope alone, so no endpoint silently demands more than the scope it declares.
     * <p>
     * This asserts that authorization passed, not that the call succeeded: a 400 or a 404 on a random id is a pass
     * here. What each scope is allowed to do is the subject of the tests below.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("endpoints")
    @DisplayName("Endpoint accepts its own scope alone")
    void endpoint_shouldBeAuthorized_whenOnlyItsScopeIsGranted(String endpoint, String scope,
                                                               AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        int status = mockMvc.perform(request.with(user("alice", scope))).andReturn().getResponse().getStatus();

        assertThat(status).isNotIn(401, 403).isLessThan(500);
    }

    // ---- Caller identity ----

    @Test
    @DisplayName("Denied caller lookup returns 403")
    void caller_shouldBeDenied_whenUnknownToReferenceData() throws Exception {
        // Given: a valid token, with every scope, for a user whose lookup is denied (simulated by currentUserId()).
        // Proven here: the endpoints below answer 403 instead of serving data.
        RequestPostProcessor mallory = user("mallory", ALL_SCOPES);

        // When & Then
        mockMvc.perform(get(RESOURCES_PATH).with(mallory))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code", is("ACCESS_DENIED")));
        mockMvc.perform(get(FOLDERS_PATH).with(mallory)).andExpect(status().isForbidden());
        mockMvc.perform(post(FOLDERS_PATH + "/me").with(mallory)).andExpect(status().isForbidden());
        mockMvc.perform(json(post(SEARCH_PATH), new SearchRequest("doc", 10, null, null)).with(mallory))
                .andExpect(status().isForbidden());
    }

    /**
     * When the caller cannot be resolved because reference-data is down, the listing answers 502
     * REFERENCE_DATA_UNAVAILABLE.
     */
    @Test
    @DisplayName("findAll : Reference-data outage returns 502")
    void caller_shouldBeRefusedWithAnOutage_whenReferenceDataIsUnavailable() throws Exception {
        // Pre-Checks
        mockMvc.perform(get(RESOURCES_PATH).with(alice())).andExpect(status().isOk());

        // Given
        doThrow(new ReferenceDataUnavailableException(new RuntimeException("down")))
                .when(referenceDataRepository).getCurrentUserId();

        // When & Then
        mockMvc.perform(get(RESOURCES_PATH).with(alice()))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code", is("REFERENCE_DATA_UNAVAILABLE")));
    }

    /**
     * Every write needing the group lookup reports the outage and writes nothing while the service is unreachable.
     */
    @Test
    @DisplayName("Group lookup outage blocks writes")
    void write_shouldFailWithoutWriting_whenTheGroupLookupIsUnavailable() throws Exception {
        // Given
        String folderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);

        // Pre-Checks: while the service answers, alice does rename that folder and fill it
        updateFolder(alice(), folderId, "archive", "/", TEAM_GROUP_ID).andExpect(status().isOk());
        createFolder(alice(), "notes", "/archive");
        String resourceId = createResource(alice(), "minutes", folderId);
        assertThat(completePathOf(folderId)).isEqualTo("/archive");
        assertThat(childNamesOf(folderId)).containsExactly("notes");
        assertThat(resourceNamesIn(folderId)).containsExactly("minutes");

        // When: both group lookups backing the write checks go down
        ReferenceDataUnavailableException outage = new ReferenceDataUnavailableException(new RuntimeException("down"));
        doThrow(outage).when(referenceDataRepository).getGroupWriteAccess();
        doThrow(outage).when(referenceDataRepository).hasGroupWriteAccess(any());

        // Then: every write needing that lookup reports the outage, on folders and on resources alike
        assertOutage(updateFolder(alice(), folderId, "renamed", "/", TEAM_GROUP_ID));
        assertOutage(requestFolder(alice(), "drafts", "/archive", TEAM_GROUP_ID, ROOT_GROUP_ID));
        assertOutage(mockMvc.perform(delete(FOLDERS_PATH + "/" + folderId).with(alice())));
        assertOutage(requestResource(alice(), "report", folderId));
        assertOutage(renameResource(alice(), resourceId));
        assertOutage(mockMvc.perform(post(RESOURCES_PATH + "/" + resourceId + "/reprocess").with(alice())));
        assertOutage(mockMvc.perform(delete(RESOURCES_PATH + "/" + resourceId).with(alice())));

        // And the folder is left exactly as the pre-checks found it
        assertThat(completePathOf(folderId)).isEqualTo("/archive");
        assertThat(childNamesOf(folderId)).containsExactly("notes");
        assertThat(resourceNamesIn(folderId)).containsExactly("minutes");
    }

    /**
     * A personal space is keyed by the user id, so renaming the user at the identity provider does not move it.
     */
    @Test
    @DisplayName("getMyDefaultFolder : Personal folder is keyed by user id, not username")
    void personalFolder_shouldFollowTheUserId_whenTheUsernameChanges() throws Exception {
        // Given
        String folderId = openPersonalFolder(alice());

        // Pre-Checks
        assertThat(completePathOf(folderId)).isEqualTo(Folder.personalPathOf(ALICE_ID));

        // When: alice is renamed at the identity provider
        doReturn(ALICE_ID).when(referenceDataRepository).getCurrentUserId();

        // Then: the same folder answers, and its path never carried the username in the first place
        assertThat(openPersonalFolder(user("alice-renamed", ALL_SCOPES))).isEqualTo(folderId);
        assertThat(completePathOf(folderId))
                .isEqualTo(Folder.personalPathOf(ALICE_ID))
                .doesNotContain("alice");
    }

    @Test
    @DisplayName("Personal space is private to its owner")
    void personalSpace_shouldBeReachableByItsOwnerOnly() throws Exception {
        // Given: a subfolder and a resource, none of which carries a group
        openPersonalFolder(alice());
        String folderId = createFolder(alice(), "notes", Folder.personalPathOf(ALICE_ID));
        String resourceId = createResource(alice(), "diary", folderId);

        // Pre-Checks
        assertThat(groupsOf(folderId)).isEmpty();

        // When & Then
        assertCanRead(alice(), folderId, resourceId);
        assertCannotRead(bob(), folderId, resourceId);
        assertCannotWrite(bob(), folderId, resourceId);
        mockMvc.perform(delete(FOLDERS_PATH + "/" + folderId).with(alice())).andExpect(status().isOk());
    }

    /**
     * A resource created without a folder lands in its creator's personal space, and is reachable by nobody else.
     */
    @Test
    @DisplayName("Folderless resource lands in the personal space")
    void personalSpace_shouldHoldTheResourcesCreatedWithoutFolder() throws Exception {
        // Given
        String resourceId = createResource(alice(), "diary", null);
        String folderId = openPersonalFolder(alice());

        // Then: the personal folder is where the resource actually sits, not merely where it can be read from
        assertThat(resourceNamesIn(folderId)).contains("diary");

        // When & Then
        assertCanRead(alice(), folderId, resourceId);
        assertCannotRead(bob(), folderId, resourceId);
        assertCannotWrite(bob(), folderId, resourceId);
    }

    /**
     * The folder of a resource decides who reaches it, whatever else the creation request names.
     * <p>
     * The rule itself is proven by the two access assertions at the end. The assertion that the named group gained
     * no folder is a migration guard, not a proof: group_permissions no longer exists on the request, so no mutation
     * of today's code can make it fail. What it still guards is the plausible wrong re-implementation -- attaching
     * the group named by the request to the folder of the resource, which would open the caller's personal space.
     */
    @Test
    @DisplayName("createResource : Only the folder of a resource shares it")
    void resource_shouldBeSharedByItsFolderOnly_whenTheRequestAlsoNamesAGroup() throws Exception {
        // Given: bob reads everything shared with the team
        joinTeam(BOB_ID, true, false);
        String personalFolderId = openPersonalFolder(alice());
        String teamFolderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);

        // Pre-Checks: of the two folders, only one is shared with the group the requests below name
        assertThat(groupsOf(personalFolderId)).isEmpty();
        assertThat(foldersSharedWith(TEAM_GROUP_ID)).containsExactly(teamFolderId);

        // When: alice creates, in each folder, a resource whose request also names the team group
        String hiddenId = createResourceNamingTheTeamGroup(alice(), "diary", null);
        String sharedId = createResourceNamingTheTeamGroup(alice(), "report", teamFolderId);

        // Then: the named group gained no folder, so only the folder of each resource decides
        assertThat(foldersSharedWith(TEAM_GROUP_ID)).containsExactly(teamFolderId);
        assertCannotRead(bob(), personalFolderId, hiddenId);
        assertCanRead(bob(), teamFolderId, sharedId);
    }

    /**
     * Creates a resource through a request that also names a group, the way the removed resource permissions did.
     * The field is unknown to {@code CreateResourceRequest} and dropped by lenient deserialization, hence the 201;
     * what the caller above checks is that naming a group there widens nobody's access.
     */
    private String createResourceNamingTheTeamGroup(RequestPostProcessor user, String name, String folderId) throws Exception {
        String payload = """
                {"name": "%s", "content": "Content of %s", "source_type": "TEXT", "folder_id": %s,
                 "group_permissions": [{"group_id": "%s", "permission_id": "00000000-0000-0000-0000-0000000000ff"}]}
                """.formatted(name, name, folderId == null ? "null" : "\"" + folderId + "\"", TEAM_GROUP_ID);
        return idOf(mockMvc.perform(json(post(RESOURCES_PATH), payload).with(user)).andExpect(status().isCreated()));
    }

    @Test
    @DisplayName("create : Reserved personal paths cannot be claimed")
    void personalSpace_shouldNotBeCreatedForSomeoneElse() throws Exception {
        // Given: alice may write under the root
        String bobPath = Folder.personalPathOf(BOB_ID);

        // When & Then: neither the namespace, nor the folder of bob, nor a path forged through the name
        assertRejected(requestFolder(alice(), "Users", Folder.ROOT_PATH), "FOLDER_PATH_RESERVED");
        assertRejected(requestFolder(alice(), BOB_ID.toString(), Folder.PERSONAL_FOLDERS_PATH), "FOLDER_PATH_RESERVED");
        assertRejected(requestFolder(alice(), "Users/" + BOB_ID + "/notes", Folder.ROOT_PATH), "FOLDER_NAME_INVALID");

        // And bob still gets his own personal folder
        assertThat(completePathOf(openPersonalFolder(bob()))).isEqualTo(bobPath);
    }

    @Test
    @DisplayName("Personal space rejects groups")
    void personalSpace_shouldNotBeShared() throws Exception {
        // Given
        String personalFolderId = openPersonalFolder(alice());
        String personalPath = Folder.personalPathOf(ALICE_ID);

        // When & Then
        assertRejected(requestFolder(alice(), "notes", personalPath, TEAM_GROUP_ID), "FOLDER_GROUP_NOT_ALLOWED");
        assertRejected(updateFolder(alice(), personalFolderId, ALICE_ID.toString(), Folder.PERSONAL_FOLDERS_PATH, TEAM_GROUP_ID),
                "FOLDER_GROUP_NOT_ALLOWED");
    }

    @Test
    @DisplayName("Personal folder cannot be moved or deleted")
    void personalFolder_shouldNotBeMovedNorDeleted() throws Exception {
        // Given
        String personalFolderId = openPersonalFolder(alice());

        // Pre-Checks
        assertThat(completePathOf(personalFolderId)).isEqualTo(Folder.personalPathOf(ALICE_ID));

        // When & Then
        assertRejected(updateFolder(alice(), personalFolderId, "public", Folder.ROOT_PATH), "FOLDER_PATH_RESERVED");
        assertRejected(mockMvc.perform(delete(FOLDERS_PATH + "/" + personalFolderId).with(alice())), "FOLDER_PATH_RESERVED");

        // And it is still there, untouched
        assertThat(completePathOf(personalFolderId)).isEqualTo(Folder.personalPathOf(ALICE_ID));
    }

    /**
     * The seeded root folder is reached by the members of the root group, and joining that group is what opens it.
     */
    @Test
    @DisplayName("Root folder is reached through its group")
    void seededRoot_shouldBeReachableOnlyThroughTheRootGroup() throws Exception {
        // Given: a folder shared with the team, so the listings below are never empty by accident
        joinTeam(BOB_ID, true, false);
        String teamFolderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);
        UUID rootGroupId = groupIdNamed("root");

        // Pre-Checks: the root folder is shared with that group, alice is in it and bob is not
        assertThat(groupsOf(ROOT_FOLDER_ID)).containsExactly(rootGroupId);
        assertThat(groupIdsOf(ALICE_ID)).contains(rootGroupId);
        assertThat(groupIdsOf(BOB_ID)).doesNotContain(rootGroupId);
        mockMvc.perform(get(FOLDERS_PATH + "/" + ROOT_FOLDER_ID).with(alice())).andExpect(status().isOk());
        mockMvc.perform(get(FOLDERS_PATH + "/" + ROOT_FOLDER_ID).with(bob())).andExpect(status().isNotFound());
        assertThat(idsIn(get(FOLDERS_PATH).with(bob()), "id"))
                .contains(teamFolderId)
                .doesNotContain(ROOT_FOLDER_ID);

        // When: bob joins the root group as a reader
        joinGroup(ROOT_GROUP_ID, BOB_ID, true, false);

        // Then: the root folder opens to him, exactly as it already was to alice
        mockMvc.perform(get(FOLDERS_PATH + "/" + ROOT_FOLDER_ID).with(bob())).andExpect(status().isOk());
        assertThat(idsIn(get(FOLDERS_PATH).with(bob()), "id")).contains(ROOT_FOLDER_ID);
        assertThat(idsIn(get(FOLDERS_PATH).with(alice()), "id")).contains(ROOT_FOLDER_ID);
    }

    /**
     * The namespace holding the personal folders is reached by nobody, not even by the user who created it.
     */
    @Test
    @DisplayName("Personal namespace folder stays hidden")
    void personalFoldersNamespace_shouldBeReachableByNobody() throws Exception {
        // Given: a folder both callers read, next to the namespace, so no listing below is empty by accident
        joinTeam(BOB_ID, true, false);
        String readableId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);

        // Pre-Checks: the namespace carries no group, and alice is the user it was created by
        assertThat(groupsOf(PERSONAL_NAMESPACE_FOLDER_ID)).isEmpty();
        assertThat(creatorOf("folder", PERSONAL_NAMESPACE_FOLDER_ID)).isEqualTo(ALICE_ID);

        // When & Then: neither its creator nor anybody else reaches it, directly or through a listing
        mockMvc.perform(get(FOLDERS_PATH + "/" + PERSONAL_NAMESPACE_FOLDER_ID).with(alice())).andExpect(status().isNotFound());
        mockMvc.perform(get(FOLDERS_PATH + "/" + PERSONAL_NAMESPACE_FOLDER_ID).with(bob())).andExpect(status().isNotFound());
        assertThat(idsIn(get(FOLDERS_PATH).with(alice()), "id"))
                .contains(readableId)
                .doesNotContain(PERSONAL_NAMESPACE_FOLDER_ID);
        assertThat(idsIn(get(FOLDERS_PATH).with(bob()), "id"))
                .contains(readableId)
                .doesNotContain(PERSONAL_NAMESPACE_FOLDER_ID);
        assertThat(idsIn(get(FOLDERS_PATH + "/" + ROOT_FOLDER_ID + "/children").with(alice()), "id"))
                .contains(readableId)
                .doesNotContain(PERSONAL_NAMESPACE_FOLDER_ID);
    }

    @Test
    @DisplayName("No folder group means no access")
    void folder_shouldBeUnreachable_withoutAnyOfItsGroups() throws Exception {
        // Given
        String folderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);
        String resourceId = createResource(alice(), "report", folderId);

        // Pre-Checks
        assertThat(groupsOf(folderId)).containsExactly(TEAM_GROUP_ID);
        assertCanRead(alice(), folderId, resourceId);

        // When & Then
        assertCannotRead(bob(), folderId, resourceId);
        assertCannotWrite(bob(), folderId, resourceId);
    }

    @Test
    @DisplayName("Membership without read grants nothing")
    void folder_shouldBeUnreachable_whenTheMembershipDoesNotGrantRead() throws Exception {
        // Given
        joinTeam(BOB_ID, false, false);
        String folderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);
        String resourceId = createResource(alice(), "report", folderId);

        // Pre-Checks
        assertCanRead(alice(), folderId, resourceId);

        // When & Then
        assertCannotRead(bob(), folderId, resourceId);
        assertCannotWrite(bob(), folderId, resourceId);
    }

    @Test
    @DisplayName("Read membership is read only")
    void folder_shouldBeReadOnly_whenTheMembershipOnlyGrantsRead() throws Exception {
        // Given
        joinTeam(BOB_ID, true, false);
        String folderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);
        String resourceId = createResource(alice(), "report", folderId);

        // Pre-Checks
        assertCanRead(alice(), folderId, resourceId);

        // When & Then
        assertCanRead(bob(), folderId, resourceId);
        assertCannotWrite(bob(), folderId, resourceId);
    }

    @Test
    @DisplayName("Write membership grants full write")
    void folder_shouldBeWritable_whenTheMembershipGrantsWrite() throws Exception {
        // Given
        joinTeam(BOB_ID, true, true);
        String folderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);
        String resourceId = createResource(alice(), "report", folderId);

        // Pre-Checks
        assertCanRead(bob(), folderId, resourceId);
        assertThat(creatorOf("folder", folderId)).isEqualTo(ALICE_ID);
        assertThat(creatorOf("resource", resourceId)).isEqualTo(ALICE_ID);

        // When & Then: each write is accepted, and lands
        String draftFolderId = createFolder(bob(), "drafts", "/docs");
        String draftId = createResource(bob(), "draft", folderId);
        updateFolder(bob(), folderId, "renamed", "/", TEAM_GROUP_ID).andExpect(status().isOk());
        renameResource(bob(), resourceId).andExpect(status().isOk());
        mockMvc.perform(post(RESOURCES_PATH + "/" + resourceId + "/reprocess").with(bob())).andExpect(status().isOk());

        assertThat(completePathOf(folderId)).isEqualTo("/renamed");
        assertThat(completePathOf(draftFolderId)).isEqualTo("/renamed/drafts");
        assertThat(resourceNamesIn(folderId)).containsExactlyInAnyOrder("renamed", "draft");

        // And writing does not make him the creator
        assertThat(creatorOf("folder", folderId)).isEqualTo(ALICE_ID);
        assertThat(creatorOf("resource", resourceId)).isEqualTo(ALICE_ID);

        mockMvc.perform(delete(RESOURCES_PATH + "/" + resourceId).with(bob())).andExpect(status().isOk());
        mockMvc.perform(delete(FOLDERS_PATH + "/" + folderId).with(bob())).andExpect(status().isOk());

        // And the deletions really removed the rows, folder and subtree alike
        assertThat(rowCountOf("resource", resourceId)).isZero();
        assertThat(rowCountOf("resource", draftId)).isZero();
        assertThat(rowCountOf("folder", folderId)).isZero();
        assertThat(rowCountOf("folder", draftFolderId)).isZero();
    }

    @Test
    @DisplayName("Revoked membership removes creator access")
    void folder_shouldBecomeUnreachableForItsCreator_whenTheMembershipIsRevoked() throws Exception {
        // Given: bob created both the folder and the resource
        joinTeam(BOB_ID, true, true);
        createFolder(alice(), "docs", "/", TEAM_GROUP_ID);
        String folderId = createFolder(bob(), "drafts", "/docs");
        String resourceId = createResource(bob(), "draft", folderId);

        // Pre-Checks
        assertCanRead(bob(), folderId, resourceId);
        assertThat(creatorOf("resource", resourceId)).isEqualTo(BOB_ID);

        // When
        jdbcTemplate.update("DELETE FROM reference_data.group_users WHERE user_id = ?", BOB_ID);

        // Then: having created them grants nothing, it is only kept for traceability
        assertCannotRead(bob(), folderId, resourceId);
        assertCannotWrite(bob(), folderId, resourceId);
        assertThat(creatorOf("resource", resourceId)).isEqualTo(BOB_ID);
    }

    @Test
    @DisplayName("findAllChildren : Only readable children are listed")
    void children_shouldOnlyListTheReadableOnes() throws Exception {
        // Given: a subfolder restricted to a group bob is not in
        joinTeam(BOB_ID, true, false);
        String folderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);
        String sharedId = createFolder(alice(), "shared", "/docs");
        String restrictedId = createFolder(alice(), "restricted", "/docs", ROOT_GROUP_ID);

        // Pre-Checks: alice, who is in both groups, sees the two of them
        mockMvc.perform(get(FOLDERS_PATH + "/" + folderId + "/children").with(alice()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(sharedId)))
                .andExpect(jsonPath("$[*].id", hasItem(restrictedId)));

        // When & Then
        mockMvc.perform(get(FOLDERS_PATH + "/" + folderId + "/children").with(bob()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(sharedId)))
                .andExpect(jsonPath("$[*].id", not(hasItem(restrictedId))));
    }

    @Test
    @DisplayName("Unwritable group cannot be attached")
    void groups_shouldNotBeAttached_withoutWriteAccessToThem() throws Exception {
        // Given: bob may write in the folder, but not on the root group
        joinTeam(BOB_ID, true, true);
        String folderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);

        // Pre-Checks
        assertThat(groupsOf(folderId)).containsExactly(TEAM_GROUP_ID);

        // When & Then
        assertRejected(requestFolder(bob(), "drafts", "/docs", TEAM_GROUP_ID, ROOT_GROUP_ID), "FOLDER_GROUP_ACCESS_DENIED");
        assertRejected(updateFolder(bob(), folderId, "docs", "/", TEAM_GROUP_ID, ROOT_GROUP_ID), "FOLDER_GROUP_ACCESS_DENIED");
        assertThat(groupsOf(folderId)).containsExactly(TEAM_GROUP_ID);
    }

    // ---- Moving a folder changes who reaches it ----

    @Test
    @DisplayName("update : Move requires write access on new parent")
    void move_shouldBeRejected_withoutWriteAccessToTheNewParent() throws Exception {
        // Given
        joinTeam(BOB_ID, true, true);
        String folderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);
        createFolder(alice(), "restricted", "/", ROOT_GROUP_ID);

        // Pre-Checks
        assertThat(completePathOf(folderId)).isEqualTo("/docs");

        // When & Then
        updateFolder(bob(), folderId, "docs", "/restricted", TEAM_GROUP_ID).andExpect(status().isNotFound());
        assertThat(completePathOf(folderId)).isEqualTo("/docs");
    }

    /**
     * A shared folder cannot be taken into a personal space: the group it is shared with would lose it silently.
     */
    @Test
    @DisplayName("update : Move into a personal space is refused")
    void move_shouldBeRejected_whenItWouldEnterThePersonalSpace() throws Exception {
        // Given: a subfolder and its resource, shared with bob
        joinTeam(BOB_ID, true, true);
        openPersonalFolder(alice());
        String folderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);
        String childId = createFolder(alice(), "child", "/docs");
        String resourceId = createResource(alice(), "report", childId);

        // Pre-Checks
        assertThat(completePathOf(childId)).isEqualTo("/docs/child");
        assertThat(groupsOf(folderId)).containsExactly(TEAM_GROUP_ID);
        assertCanRead(bob(), childId, resourceId);

        // When & Then
        assertRejected(updateFolder(alice(), folderId, "docs", Folder.personalPathOf(ALICE_ID)), "FOLDER_PATH_RESERVED");

        // And nothing moved, so bob kept everything the pre-checks found
        assertThat(completePathOf(childId)).isEqualTo("/docs/child");
        assertThat(groupsOf(childId)).containsExactly(TEAM_GROUP_ID);
        assertCanRead(bob(), childId, resourceId);
    }

    // ---- Who reaches what ----

    private void assertCanRead(RequestPostProcessor user, String folderId, String resourceId) throws Exception {
        mockMvc.perform(get(FOLDERS_PATH + "/" + folderId).with(user)).andExpect(status().isOk());
        mockMvc.perform(get(RESOURCES_PATH + "/" + resourceId).with(user)).andExpect(status().isOk());
        mockMvc.perform(get(RESOURCES_PATH + "/" + resourceId + "/content").with(user)).andExpect(status().isOk());

        assertThat(idsVisibleTo(user, folderId, resourceId)).allSatisfy(ids -> assertThat(ids).containsAnyOf(folderId, resourceId));
    }

    private void assertCannotRead(RequestPostProcessor user, String folderId, String resourceId) throws Exception {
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
    private List<List<String>> idsVisibleTo(RequestPostProcessor user, String folderId, String resourceId) throws Exception {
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

    private void assertCannotWrite(RequestPostProcessor user, String folderId, String resourceId) throws Exception {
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

    private static void assertRejected(ResultActions result, String expectedCode) throws Exception {
        result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is(expectedCode)));
    }

    private static void assertOutage(ResultActions result) throws Exception {
        result.andExpect(status().isBadGateway()).andExpect(jsonPath("$.code", is("REFERENCE_DATA_UNAVAILABLE")));
    }

    private String openPersonalFolder(RequestPostProcessor user) throws Exception {
        return idOf(mockMvc.perform(post(FOLDERS_PATH + "/me").with(user)).andExpect(status().isOk()));
    }

    private String createFolder(RequestPostProcessor user, String name, String path, UUID... groupIds) throws Exception {
        return idOf(requestFolder(user, name, path, groupIds).andExpect(status().isCreated()));
    }

    private ResultActions requestFolder(RequestPostProcessor user, String name, String path, UUID... groupIds) throws Exception {
        return mockMvc.perform(json(post(FOLDERS_PATH), new FolderRequest(name, path, List.of(groupIds))).with(user));
    }

    private ResultActions updateFolder(RequestPostProcessor user, String folderId, String name, String path, UUID... groupIds) throws Exception {
        return mockMvc.perform(json(put(FOLDERS_PATH + "/" + folderId), new FolderRequest(name, path, List.of(groupIds))).with(user));
    }

    private String createResource(RequestPostProcessor user, String name, String folderId) throws Exception {
        return idOf(requestResource(user, name, folderId).andExpect(status().isCreated()));
    }

    private ResultActions requestResource(RequestPostProcessor user, String name, String folderId) throws Exception {
        return mockMvc.perform(json(post(RESOURCES_PATH), resourceRequest(name, folderId)).with(user));
    }

    private ResultActions renameResource(RequestPostProcessor user, String resourceId) throws Exception {
        return mockMvc.perform(json(patch(RESOURCES_PATH + "/" + resourceId), "{\"name\": \"renamed\"}").with(user));
    }

    private static CreateResourceRequest resourceRequest(String name, String folderId) {
        return new CreateResourceRequest(name, "Content of " + name, null, "TEXT", null,
                folderId == null ? null : UUID.fromString(folderId));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, Object body) {
        try {
            return request.contentType(MediaType.APPLICATION_JSON)
                    .content(body instanceof String json ? json : objectMapper.writeValueAsString(body));
        } catch (Exception e) {
            throw new IllegalArgumentException(e);
        }
    }

    private static String idOf(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString()).get("id").asText();
    }

    private List<String> idsIn(RequestBuilder request, String field) throws Exception {
        String body = mockMvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).findValuesAsText(field);
    }

    private static RequestPostProcessor alice() {
        return user("alice", ALL_SCOPES);
    }

    private static RequestPostProcessor bob() {
        return user("bob", ALL_SCOPES);
    }

    private static RequestPostProcessor user(String username, String... scopes) {
        return jwt()
                .jwt(token -> token
                        .claim("preferred_username", username)
                        .subject(username)
                        .issuer("https://localhost/idp"))
                .authorities(Stream.of(scopes).map(SimpleGrantedAuthority::new).toArray(SimpleGrantedAuthority[]::new));
    }

    private static UUID currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        String username = ((Jwt) authentication.getPrincipal()).getClaimAsString("preferred_username");
        return switch (username) {
            case "alice" -> ALICE_ID;
            case "bob" -> BOB_ID;
            default -> throw new AccessDeniedException("No reference-data user for " + username);
        };
    }

    private List<UUID> writableGroupIds() {
        return jdbcTemplate.queryForList("""
                SELECT gu.group_id
                FROM reference_data.group_users gu
                INNER JOIN reference_data.permissions p ON gu.permission_id = p.id
                WHERE gu.user_id = ? AND (p.can_write OR p.is_admin)
                """, UUID.class, currentUserId());
    }

    /**
     * Removes everything this class writes into reference-data, keeping what the migrations seeded: the alice user,
     * the root group, its two permissions and the membership binding them. Without this the class would only be
     * isolated by a surrounding transaction, and re-running it twice would collide on {@code users_pkey}.
     */
    private void cleanReferenceData() {
        jdbcTemplate.update("DELETE FROM reference_data.group_users WHERE NOT (group_id = ? AND user_id = ?)",
                ROOT_GROUP_ID, ALICE_ID);
        jdbcTemplate.update("DELETE FROM reference_data.permissions WHERE name LIKE 'permission-%'");
        jdbcTemplate.update("DELETE FROM reference_data.groups WHERE id = ?", TEAM_GROUP_ID);
        jdbcTemplate.update("DELETE FROM reference_data.users WHERE id = ?", BOB_ID);
    }

    private void joinTeam(UUID userId, boolean canRead, boolean canWrite) {
        joinGroup(TEAM_GROUP_ID, userId, canRead, canWrite);
    }

    private void joinGroup(UUID groupId, UUID userId, boolean canRead, boolean canWrite) {
        UUID permissionId = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO reference_data.permissions (id, name, can_read, can_write) VALUES (?, ?, ?, ?)",
                permissionId, "permission-" + permissionId, canRead, canWrite);
        jdbcTemplate.update("INSERT INTO reference_data.group_users (group_id, user_id, permission_id) VALUES (?, ?, ?)",
                groupId, userId, permissionId);
    }

    private List<UUID> groupIdsOf(UUID userId) {
        return jdbcTemplate.queryForList(
                "SELECT group_id FROM reference_data.group_users WHERE user_id = ?", UUID.class, userId);
    }

    // ---- Stored state ----

    private String completePathOf(String folderId) {
        return jdbcTemplate.queryForObject(
                "SELECT complete_path FROM knowledge.folder WHERE id = ?::uuid", String.class, folderId);
    }

    private List<UUID> groupsOf(String folderId) {
        return jdbcTemplate.queryForList(
                "SELECT group_id FROM knowledge.folder_group WHERE folder_id = ?::uuid", UUID.class, folderId);
    }

    private List<String> childNamesOf(String folderId) {
        return jdbcTemplate.queryForList(
                "SELECT name FROM knowledge.folder WHERE parent_id = ?::uuid", String.class, folderId);
    }

    private List<String> resourceNamesIn(String folderId) {
        return jdbcTemplate.queryForList(
                "SELECT name FROM knowledge.resource WHERE folder_id = ?::uuid", String.class, folderId);
    }

    private List<String> foldersSharedWith(UUID groupId) {
        return jdbcTemplate.queryForList(
                "SELECT folder_id::text FROM knowledge.folder_group WHERE group_id = ?", String.class, groupId);
    }

    private UUID groupIdNamed(String name) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM reference_data.groups WHERE name = ?", UUID.class, name);
    }

    private int rowCountOf(String table, String id) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM knowledge." + table + " WHERE id = ?::uuid", Integer.class, id);
    }

    private UUID creatorOf(String table, String id) {
        return jdbcTemplate.queryForObject(
                "SELECT created_by_user_id FROM knowledge." + table + " WHERE id = ?::uuid", UUID.class, id);
    }
}
