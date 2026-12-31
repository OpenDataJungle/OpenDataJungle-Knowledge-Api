package com.opendatajungle.knowledge.api.infra.repository;

import com.opendatajungle.commons.business.exception.AccessDeniedException;
import com.opendatajungle.commons.business.service.AuthenticationUseCase;
import com.opendatajungle.knowledge.api.business.exception.ReferenceDataUnavailableException;
import com.opendatajungle.knowledge.api.infra.dto.GroupUserResponse;
import com.opendatajungle.knowledge.api.infra.service.CurrentUserIdCache;
import com.opendatajungle.knowledge.api.infra.dto.PaginatedResponse;
import com.opendatajungle.knowledge.api.infra.dto.UserResponse;
import com.opendatajungle.knowledge.api.infra.properties.OpenDataJungleReferenceDataApiProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@Slf4j
public class ReferenceDataRepository {
    public static final String AUTHORIZATION = "Authorization";
    public static final String BEARER = "Bearer ";
    private final RestClient restClient;
    private final OpenDataJungleReferenceDataApiProperties openDataJungleReferenceDataApiProperties;
    private final AuthenticationUseCase authenticationUseCase;
    private final CurrentUserIdCache currentUserIdCache;

    public ReferenceDataRepository(RestClient.Builder restClientBuilder, OpenDataJungleReferenceDataApiProperties openDataJungleReferenceDataApiProperties, AuthenticationUseCase authenticationUseCase, CurrentUserIdCache currentUserIdCache) {
        this.restClient = restClientBuilder.baseUrl(openDataJungleReferenceDataApiProperties.getBaseUrl()).build();
        this.openDataJungleReferenceDataApiProperties = openDataJungleReferenceDataApiProperties;
        this.authenticationUseCase = authenticationUseCase;
        this.currentUserIdCache = currentUserIdCache;
    }

    public boolean hasGroupWriteAccess(final List<UUID> groupIds) {
        return getGroupWriteAccess().containsAll(groupIds);
    }

    public List<UUID> getGroupWriteAccess() {
        UUID userId = getCurrentUserId();

        try {
            String bearerToken = authenticationUseCase.getToken().orElse("");

            PaginatedResponse<GroupUserResponse> response = restClient.get()
                    .uri(this.openDataJungleReferenceDataApiProperties.getUserGroupsByUserId(), userId)
                    .header(AUTHORIZATION, BEARER + bearerToken)
                    .retrieve()
                    .body(new ParameterizedTypeReference<PaginatedResponse<GroupUserResponse>>() {
                    });

            return Optional.ofNullable(response).map(PaginatedResponse::content).orElse(List.of()).stream()
                    .filter(groupUser -> groupUser.getPermission().getCanWrite() || groupUser.getPermission().getIsAdmin())
                    .map(groupUser -> groupUser.getGroup().getId())
                    .toList();
        } catch (HttpClientErrorException e) {
            log.error("Reference-data refused the group lookup for user {}: {}", userId, e.getMessage(), e);
            if (isAccessRefused(e)) {
                return List.of();
            }
            throw new ReferenceDataUnavailableException(e);
        } catch (Exception e) {
            log.error("Error while getting group write access for user {}: {}", userId, e.getMessage(), e);
            throw new ReferenceDataUnavailableException(e);
        }
    }

    public UUID getCurrentUserId() {
        return currentUserIdCache.get(this::fetchCurrentUserId);
    }

    private UUID fetchCurrentUserId() {
        UserResponse userResponse;
        try {
            String bearerToken = authenticationUseCase.getToken().orElse("");

            userResponse = restClient.post()
                    .uri(this.openDataJungleReferenceDataApiProperties.getUserMe())
                    .header(AUTHORIZATION, BEARER + bearerToken)
                    .retrieve()
                    .body(UserResponse.class);
        } catch (HttpClientErrorException e) {
            log.error("Reference-data refused the current user lookup: {}", e.getMessage(), e);
            if (isAccessRefused(e)) {
                throw new AccessDeniedException("Access denied");
            }
            throw new ReferenceDataUnavailableException(e);
        } catch (Exception e) {
            log.error("Error while getting current user ID: {}", e.getMessage(), e);
            throw new ReferenceDataUnavailableException(e);
        }

        if (userResponse == null || userResponse.getId() == null) {
            log.error("Reference-data returned no identity for the current user");
            throw new AccessDeniedException("Access denied");
        }
        return userResponse.getId();
    }

    private static boolean isAccessRefused(HttpClientErrorException e) {
        return e.getStatusCode() == HttpStatus.UNAUTHORIZED || e.getStatusCode() == HttpStatus.FORBIDDEN;
    }
}
