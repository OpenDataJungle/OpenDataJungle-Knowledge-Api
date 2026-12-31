package com.opendatajungle.knowledge.api.infra.repository;

import com.opendatajungle.commons.business.exception.AccessDeniedException;
import com.opendatajungle.knowledge.api.business.exception.ReferenceDataUnavailableException;
import com.opendatajungle.commons.business.service.AuthenticationUseCase;
import com.opendatajungle.knowledge.api.infra.dto.GroupResponse;
import com.opendatajungle.knowledge.api.infra.dto.GroupUserResponse;
import com.opendatajungle.knowledge.api.infra.dto.PaginatedResponse;
import com.opendatajungle.knowledge.api.infra.dto.PermissionResponse;
import com.opendatajungle.knowledge.api.infra.dto.UserResponse;
import com.opendatajungle.knowledge.api.infra.properties.OpenDataJungleReferenceDataApiProperties;
import com.opendatajungle.knowledge.api.infra.service.CurrentUserIdCache;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings({"unchecked", "rawtypes"})
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ReferenceDataRepositoryTest {

    @Mock
    private RestClient.Builder restClientBuilder;

    @Mock
    private RestClient restClient;

    @Mock
    private RestClient.RequestHeadersUriSpec uriSpec;

    @Mock
    private RestClient.RequestHeadersSpec headersSpec;

    @Mock
    private RestClient.RequestBodyUriSpec bodyUriSpec;

    @Mock
    private RestClient.RequestBodySpec bodySpec;

    @Mock
    private RestClient.ResponseSpec responseSpec;

    @Mock
    private AuthenticationUseCase authenticationUseCase;

    private ReferenceDataRepository repository;

    @BeforeEach
    void setUp() {
        OpenDataJungleReferenceDataApiProperties properties = new OpenDataJungleReferenceDataApiProperties();
        properties.setBaseUrl("http://localhost:8083/api/v1");
        properties.setUserMe("/users/me");
        properties.setUserGroupsByUserId("/users/{userId}/groups");

        when(restClientBuilder.baseUrl("http://localhost:8083/api/v1")).thenReturn(restClientBuilder);
        when(restClientBuilder.build()).thenReturn(restClient);

        // ReferenceDataRepository's constructor calls restClientBuilder.baseUrl(...).build() directly,
        // so it must be built after the builder stubs above are in place (@InjectMocks would run too early).
        repository = new ReferenceDataRepository(restClientBuilder, properties, authenticationUseCase, new CurrentUserIdCache());

        when(restClient.get()).thenReturn(uriSpec);
        when(uriSpec.uri(anyString(), any(Object[].class))).thenReturn(headersSpec);
        when(headersSpec.header(anyString(), anyString())).thenReturn(headersSpec);
        when(headersSpec.retrieve()).thenReturn(responseSpec);

        // getUserId() resolves the caller's own user via POST /users/me (bearer token identity)
        when(restClient.post()).thenReturn(bodyUriSpec);
        when(bodyUriSpec.uri(anyString())).thenReturn(bodySpec);
        when(bodySpec.header(anyString(), anyString())).thenReturn(bodySpec);
        when(bodySpec.retrieve()).thenReturn(responseSpec);

        when(authenticationUseCase.getToken()).thenReturn(Optional.of("bearer-token"));
    }

    @Test
    @DisplayName("hasGroupWriteAccess : Missing user denies write check")
    void hasGroupWriteAccess_shouldThrowAccessDenied_whenUserLookupReturnsNoUser() {
        // Given
        when(responseSpec.body(UserResponse.class)).thenReturn(null);

        // When & Then
        assertThatThrownBy(() -> repository.hasGroupWriteAccess(List.of(UUID.randomUUID())))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("hasGroupWriteAccess : Write permission grants group write")
    void hasGroupWriteAccess_shouldReturnTrue_whenGroupGrantsWritePermission() {
        // Given
        UUID userId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        stubUserLookup(userId);
        stubGroupsLookup(List.of(groupUser(groupId, true, false)));

        // When
        boolean result = repository.hasGroupWriteAccess(List.of(groupId));

        // Then
        assertThat(result).isTrue();
    }

    @Test
    @DisplayName("hasGroupWriteAccess : Admin permission grants group write")
    void hasGroupWriteAccess_shouldReturnTrue_whenGroupGrantsAdminPermission() {
        // Given
        UUID userId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        stubUserLookup(userId);
        stubGroupsLookup(List.of(groupUser(groupId, false, true)));

        // When
        boolean result = repository.hasGroupWriteAccess(List.of(groupId));

        // Then
        assertThat(result).isTrue();
    }

    @Test
    @DisplayName("hasGroupWriteAccess : Unmatched group is not writable")
    void hasGroupWriteAccess_shouldReturnFalse_whenNoRequestedGroupMatches() {
        // Given
        UUID userId = UUID.randomUUID();
        stubUserLookup(userId);
        stubGroupsLookup(List.of(groupUser(UUID.randomUUID(), true, false)));

        // When
        boolean result = repository.hasGroupWriteAccess(List.of(UUID.randomUUID()));

        // Then
        assertThat(result).isFalse();
    }

    @Test
    @DisplayName("hasGroupWriteAccess : One read-only group refuses the whole set")
    void hasGroupWriteAccess_shouldReturnFalse_whenOnlySomeRequestedGroupsAreWritable() {
        // Given
        UUID writableGroupId = UUID.randomUUID();
        UUID readOnlyGroupId = UUID.randomUUID();
        stubUserLookup(UUID.randomUUID());
        stubGroupsLookup(List.of(
                groupUser(writableGroupId, true, false),
                groupUser(readOnlyGroupId, false, false)));

        // When & Then
        assertThat(repository.hasGroupWriteAccess(List.of(writableGroupId, readOnlyGroupId))).isFalse();
    }

    @Test
    @DisplayName("hasGroupWriteAccess : All writable groups are accepted")
    void hasGroupWriteAccess_shouldReturnTrue_whenAllRequestedGroupsAreWritable() {
        // Given
        UUID firstGroupId = UUID.randomUUID();
        UUID secondGroupId = UUID.randomUUID();
        stubUserLookup(UUID.randomUUID());
        stubGroupsLookup(List.of(
                groupUser(firstGroupId, true, false),
                groupUser(secondGroupId, false, true)));

        // When & Then
        assertThat(repository.hasGroupWriteAccess(List.of(firstGroupId, secondGroupId))).isTrue();
    }

    @Test
    @DisplayName("hasGroupWriteAccess : Refused lookup grants no group")
    void hasGroupWriteAccess_shouldReturnFalse_whenTheServiceRefusesTheLookup() {
        // Given: the service answered, so the caller simply holds no writable group
        UUID userId = UUID.randomUUID();
        stubUserLookup(userId);
        when(responseSpec.body(any(ParameterizedTypeReference.class)))
                .thenThrow(HttpClientErrorException.create(HttpStatus.FORBIDDEN, "Forbidden", HttpHeaders.EMPTY, null, null));

        // When & Then
        assertThat(repository.hasGroupWriteAccess(List.of(UUID.randomUUID()))).isFalse();
    }

    @Test
    @DisplayName("hasGroupWriteAccess : Outage fails the group write check")
    void hasGroupWriteAccess_shouldThrowReferenceDataUnavailable_whenTheServiceCannotBeReached() {
        // Given: write access is now the only signal, so an outage must not read as "no access"
        UUID userId = UUID.randomUUID();
        stubUserLookup(userId);
        when(responseSpec.body(any(ParameterizedTypeReference.class))).thenThrow(new RuntimeException("service down"));

        // When & Then
        assertThatThrownBy(() -> repository.hasGroupWriteAccess(List.of(UUID.randomUUID())))
                .isInstanceOf(ReferenceDataUnavailableException.class);
    }

    @Test
    @DisplayName("getCurrentUserId : Rejected token is an access denial")
    void getCurrentUserId_shouldThrowAccessDenied_whenTheServiceRefusesTheCaller() {
        // Given: a rejected token is an authorization failure, not an upstream outage
        when(responseSpec.body(UserResponse.class))
                .thenThrow(HttpClientErrorException.create(HttpStatus.UNAUTHORIZED, "Unauthorized", HttpHeaders.EMPTY, null, null));

        // When & Then
        assertThatThrownBy(() -> repository.getCurrentUserId())
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("getCurrentUserId : Unexpected client error is an outage")
    void getCurrentUserId_shouldThrowReferenceDataUnavailable_whenTheServiceAnswersWithAnUnexpectedClientError() {
        // Given: a 404 on the lookup says nothing about the caller's rights
        when(responseSpec.body(UserResponse.class))
                .thenThrow(HttpClientErrorException.create(HttpStatus.NOT_FOUND, "Not Found", HttpHeaders.EMPTY, null, null));

        // When & Then
        assertThatThrownBy(() -> repository.getCurrentUserId())
                .isInstanceOf(ReferenceDataUnavailableException.class);
    }

    @Test
    @DisplayName("getCurrentUserId : Unreachable user lookup is an outage")
    void getCurrentUserId_shouldThrowReferenceDataUnavailable_whenTheServiceCannotBeReached() {
        // Given: an outage must not look like an authorization refusal
        when(restClient.post()).thenThrow(new IllegalStateException("connection refused"));

        // When & Then
        assertThatThrownBy(() -> repository.getCurrentUserId())
                .isInstanceOf(ReferenceDataUnavailableException.class);
    }

    @Test
    @DisplayName("getCurrentUserId : Cache instance resolves the caller once")
    void getCurrentUserId_shouldResolveTheCallerOnce_andReuseThatIdentityWithinOneCacheInstance() {
        // Given
        UUID aliceId = UUID.randomUUID();
        UUID bobId = UUID.randomUUID();
        stubUserLookup(aliceId);

        // Pre-Checks: the first call does reach the service and yields that identity
        assertThat(repository.getCurrentUserId()).isEqualTo(aliceId);
        verify(restClient, times(1)).post();

        // When: the service would now answer with somebody else
        stubUserLookup(bobId);
        UUID resolvedAgain = repository.getCurrentUserId();

        // Then: the identity already resolved is reused, the service is not asked again
        assertThat(resolvedAgain).isEqualTo(aliceId);
        verify(restClient, times(1)).post();
    }

    @Test
    @DisplayName("getCurrentUserId : User answer without id is denied")
    void getCurrentUserId_shouldThrowAccessDenied_whenTheServiceAnswersWithoutAnIdentity() {
        // Given: an answer carrying no id identifies nobody, so it cannot be trusted as a caller
        when(responseSpec.body(UserResponse.class)).thenReturn(new UserResponse());

        // When & Then
        assertThatThrownBy(() -> repository.getCurrentUserId())
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("getGroupWriteAccess : Missing user denies writable group listing")
    void getGroupWriteAccess_shouldThrowAccessDenied_whenUserLookupReturnsNoUser() {
        // Given
        when(responseSpec.body(UserResponse.class)).thenReturn(null);

        // When & Then
        assertThatThrownBy(() -> repository.getGroupWriteAccess())
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("getGroupWriteAccess : Only writable groups are listed")
    void getGroupWriteAccess_shouldReturnOnlyWritableGroupIds() {
        // Given
        UUID userId = UUID.randomUUID();
        UUID writableGroupId = UUID.randomUUID();
        UUID readOnlyGroupId = UUID.randomUUID();
        stubUserLookup(userId);
        stubGroupsLookup(List.of(
                groupUser(writableGroupId, true, false),
                groupUser(readOnlyGroupId, false, false)));

        // When
        List<UUID> result = repository.getGroupWriteAccess();

        // Then
        assertThat(result).containsExactly(writableGroupId);
    }

    @Test
    @DisplayName("getGroupWriteAccess : Refused group lookup lists no group")
    void getGroupWriteAccess_shouldReturnEmptyList_whenTheServiceRefusesTheLookup() {
        // Given
        UUID userId = UUID.randomUUID();
        stubUserLookup(userId);
        when(responseSpec.body(any(ParameterizedTypeReference.class)))
                .thenThrow(HttpClientErrorException.create(HttpStatus.FORBIDDEN, "Forbidden", HttpHeaders.EMPTY, null, null));

        // When & Then
        assertThat(repository.getGroupWriteAccess()).isEmpty();
    }

    @Test
    @DisplayName("getGroupWriteAccess : Unexpected client error is an outage")
    void getGroupWriteAccess_shouldThrowReferenceDataUnavailable_whenTheServiceAnswersWithAnUnexpectedClientError() {
        // Given: a 404 on the lookup must not read as "no writable group"
        stubUserLookup(UUID.randomUUID());
        when(responseSpec.body(any(ParameterizedTypeReference.class)))
                .thenThrow(HttpClientErrorException.create(HttpStatus.NOT_FOUND, "Not Found", HttpHeaders.EMPTY, null, null));

        // When & Then
        assertThatThrownBy(() -> repository.getGroupWriteAccess())
                .isInstanceOf(ReferenceDataUnavailableException.class);
    }

    @Test
    @DisplayName("getGroupWriteAccess : Unreachable group lookup is an outage")
    void getGroupWriteAccess_shouldThrowReferenceDataUnavailable_whenTheServiceCannotBeReached() {
        // Given
        UUID userId = UUID.randomUUID();
        stubUserLookup(userId);
        when(responseSpec.body(any(ParameterizedTypeReference.class))).thenThrow(new RuntimeException("service down"));

        // When & Then
        assertThatThrownBy(() -> repository.getGroupWriteAccess())
                .isInstanceOf(ReferenceDataUnavailableException.class);
    }

    private void stubUserLookup(UUID userId) {
        UserResponse userResponse = new UserResponse();
        userResponse.setId(userId);
        when(responseSpec.body(UserResponse.class)).thenReturn(userResponse);
    }

    private void stubGroupsLookup(List<GroupUserResponse> content) {
        PaginatedResponse<GroupUserResponse> page = new PaginatedResponse<>(content, content.size(), 1, 0, content.size());
        when(responseSpec.body(any(ParameterizedTypeReference.class))).thenReturn(page);
    }

    private static GroupUserResponse groupUser(UUID groupId, boolean canWrite, boolean isAdmin) {
        GroupResponse group = new GroupResponse();
        group.setId(groupId);
        PermissionResponse permission = new PermissionResponse();
        permission.setCanWrite(canWrite);
        permission.setIsAdmin(isAdmin);
        GroupUserResponse groupUser = new GroupUserResponse();
        groupUser.setGroup(group);
        groupUser.setPermission(permission);
        return groupUser;
    }
}
