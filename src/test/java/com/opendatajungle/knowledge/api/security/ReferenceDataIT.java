package com.opendatajungle.knowledge.api.security;

import com.opendatajungle.knowledge.api.business.exception.ReferenceDataUnavailableException;
import com.opendatajungle.knowledge.api.client.dto.FolderRequest;
import com.opendatajungle.knowledge.api.client.dto.SearchRequest;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.StatementCallback;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ReferenceDataIT extends AccessControlTestBase {
    @Autowired
    private DataSource dataSource;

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
     * A slow reference-data must not drain the connection pool: no connection is held while it is being called.
     */
    @Test
    @DisplayName("No database connection is held during a reference-data call")
    void referenceDataCalls_shouldNotHoldADatabaseConnection() throws Exception {
        // Given
        String folderId = createFolder(alice(), "docs", "/", TEAM_GROUP_ID);
        String resourceId = createResource(alice(), "report", folderId);
        createFolder(alice(), "target", "/", TEAM_GROUP_ID);
        List<Integer> heldConnections = new ArrayList<>();
        doAnswer(_ -> {
            heldConnections.add(activeConnections());
            return currentUserId();
        }).when(referenceDataRepository).getCurrentUserId();
        doAnswer(_ -> {
            heldConnections.add(activeConnections());
            return writableGroupIds();
        }).when(referenceDataRepository).getGroupWriteAccess();
        List<UUID> checkedGroupIds = new ArrayList<>();
        doAnswer(invocation -> {
            heldConnections.add(activeConnections());
            List<UUID> groupIds = invocation.getArgument(0);
            checkedGroupIds.addAll(groupIds);
            return writableGroupIds().containsAll(groupIds);
        }).when(referenceDataRepository).hasGroupWriteAccess(any());

        // Pre-Checks: the pool does count the connection a query takes, and none is in use before the calls
        assertThat(jdbcTemplate.execute((StatementCallback<Integer>) _ -> activeConnections())).isEqualTo(1);
        assertThat(activeConnections()).isZero();

        // When: reads, then writes, two of which attach a group the parent or the folder does not have
        List<RequestBuilder> requests = List.of(
                get(FOLDERS_PATH).with(alice()),
                get(FOLDERS_PATH + "/roots").with(alice()),
                get(FOLDERS_PATH + "/" + folderId).with(alice()),
                get(FOLDERS_PATH + "/" + folderId + "/children").with(alice()),
                get(RESOURCES_PATH).with(alice()),
                json(post(SEARCH_PATH), new SearchRequest("content", 10, null, null)).with(alice()),
                post(FOLDERS_PATH + "/me").with(alice()),
                json(post(FOLDERS_PATH), new FolderRequest("child", "/docs", List.of(ROOT_GROUP_ID))).with(alice()),
                json(put(FOLDERS_PATH + "/" + folderId),
                        new FolderRequest("renamed", "/target", List.of(TEAM_GROUP_ID, ROOT_GROUP_ID))).with(alice()),
                json(patch(RESOURCES_PATH + "/" + resourceId), "{\"name\": \"renamed\"}").with(alice()),
                delete(RESOURCES_PATH + "/" + resourceId).with(alice()),
                delete(FOLDERS_PATH + "/" + folderId).with(alice()));

        // Then
        for (RequestBuilder request : requests) {
            heldConnections.clear();
            mockMvc.perform(request).andExpect(status().is2xxSuccessful());
            assertThat(heldConnections).isNotEmpty().containsOnly(0);
        }
        assertThat(checkedGroupIds).containsExactly(ROOT_GROUP_ID, ROOT_GROUP_ID);
    }

    private int activeConnections() throws SQLException {
        return dataSource.unwrap(HikariDataSource.class).getHikariPoolMXBean().getActiveConnections();
    }

    private static void assertOutage(ResultActions result) throws Exception {
        result.andExpect(status().isBadGateway()).andExpect(jsonPath("$.code", is("REFERENCE_DATA_UNAVAILABLE")));
    }
}
