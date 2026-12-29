package com.opendatajungle.knowledge.api.security;

import com.opendatajungle.knowledge.api.client.dto.FolderRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;

import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class EndpointScopeIT extends AccessControlTestBase {
    static Stream<Arguments> endpoints() {
        String folder = FOLDERS_PATH + "/" + UUID.randomUUID();
        String resource = RESOURCES_PATH + "/" + UUID.randomUUID();
        FolderRequest folderRequest = new FolderRequest("docs", "/", null);

        return Stream.of(
                arguments("GET /folders", "folders.read", get(FOLDERS_PATH)),
                arguments("GET /folders/roots", "folders.read", get(FOLDERS_PATH + "/roots")),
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
     * here. What each scope is allowed to do is the subject of the other classes of this package.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("endpoints")
    @DisplayName("Endpoint accepts its own scope alone")
    void endpoint_shouldBeAuthorized_whenOnlyItsScopeIsGranted(String endpoint, String scope,
                                                               AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        int status = mockMvc.perform(request.with(user("alice", scope))).andReturn().getResponse().getStatus();

        assertThat(status).isNotIn(401, 403).isLessThan(500);
    }
}
