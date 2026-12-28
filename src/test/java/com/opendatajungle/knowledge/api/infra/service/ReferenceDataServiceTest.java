package com.opendatajungle.knowledge.api.infra.service;

import com.opendatajungle.knowledge.api.infra.repository.ReferenceDataRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReferenceDataServiceTest {

    @Mock
    private ReferenceDataRepository referenceDataRepository;

    @InjectMocks
    private ReferenceDataService service;

    @Test
    @DisplayName("hasCurrentUserWriteGroupAccess : Granted group write access is reported")
    void hasCurrentUserWriteGroupAccess_shouldReturnTrue_whenRepositoryGrantsAccess() {
        // Given
        List<UUID> groupIds = List.of(UUID.randomUUID());
        when(referenceDataRepository.hasGroupWriteAccess(groupIds)).thenReturn(true);

        // When
        boolean result = service.hasCurrentUserWriteGroupAccess(groupIds);

        // Then
        assertThat(result).isTrue();
    }

    @Test
    @DisplayName("hasCurrentUserWriteGroupAccess : Refused group write access is reported")
    void hasCurrentUserWriteGroupAccess_shouldReturnFalse_whenRepositoryDeniesAccess() {
        // Given
        List<UUID> groupIds = List.of(UUID.randomUUID());
        when(referenceDataRepository.hasGroupWriteAccess(groupIds)).thenReturn(false);

        // When
        boolean result = service.hasCurrentUserWriteGroupAccess(groupIds);

        // Then
        assertThat(result).isFalse();
    }

    @Test
    @DisplayName("hasCurrentUserWriteGroupAccess : No requested group is never a write grant")
    void hasCurrentUserWriteGroupAccess_shouldReturnFalse_whenNoGroupIsRequested() {
        // When & Then
        assertThat(service.hasCurrentUserWriteGroupAccess(List.of())).isFalse();
        assertThat(service.hasCurrentUserWriteGroupAccess(null)).isFalse();
        verify(referenceDataRepository, never()).hasGroupWriteAccess(any());
    }

    @Test
    @DisplayName("getCurrentUserId : Service does not memoise the identity")
    void getCurrentUserId_shouldNotMemoiseTheIdentity_betweenCalls() {
        // Given: two successive callers, served by the same singleton use case
        UUID aliceId = UUID.randomUUID();
        UUID bobId = UUID.randomUUID();
        when(referenceDataRepository.getCurrentUserId()).thenReturn(aliceId, bobId);

        // When
        UUID firstCaller = service.getCurrentUserId();
        UUID secondCaller = service.getCurrentUserId();

        // Then: the identity of the first caller is not served again to the second
        assertThat(firstCaller).isEqualTo(aliceId);
        assertThat(secondCaller).isEqualTo(bobId);
    }
}
