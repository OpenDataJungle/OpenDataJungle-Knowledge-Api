package com.opendatajungle.knowledge.api.business.service.impl;

import com.opendatajungle.commons.business.exception.ParamException;
import com.opendatajungle.knowledge.api.business.model.PartialResource;
import com.opendatajungle.knowledge.api.business.repository.VectorStoreRepository;
import com.opendatajungle.knowledge.api.business.service.RerankerUseCase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class VectorizedResourceServiceTest {

    @Mock
    private VectorStoreRepository vectorRepository;

    @Mock
    private RerankerUseCase rerankerUseCase;

    @InjectMocks
    private VectorizedResourceService service;

    @Test
    @DisplayName("currentUserSearchSimilar : Blank search query is rejected")
    void currentUserSearchSimilar_shouldThrowParamException_whenQueryIsBlank() {
        // When & Then
        assertThatThrownBy(() -> service.currentUserSearchSimilar(" ", 5, 0.5, null))
                .isInstanceOf(ParamException.class)
                .satisfies(ex -> assertThat(((ParamException) ex).getCode()).isEqualTo("REQUIRED"));
    }

    @Test
    @DisplayName("currentUserSearchSimilar : Candidate pool is three times the limit")
    void currentUserSearchSimilar_shouldFetchCandidatePoolAndRerankDownToLimit() {
        // Given
        List<UUID> resourceIds = List.of(UUID.randomUUID());
        PartialResource candidate1 = new PartialResource();
        PartialResource candidate2 = new PartialResource();
        List<PartialResource> candidates = List.of(candidate1, candidate2);
        List<PartialResource> reranked = List.of(candidate1);

        when(vectorRepository.currentUserSearchSimilar("opendatajungle", 15, 0.5, resourceIds)).thenReturn(candidates);
        when(rerankerUseCase.rerank("opendatajungle", candidates, 5)).thenReturn(reranked);

        // When
        List<PartialResource> result = service.currentUserSearchSimilar("opendatajungle", 5, 0.5, resourceIds);

        // Then
        assertThat(result).isEqualTo(reranked);
        verify(vectorRepository).currentUserSearchSimilar("opendatajungle", 15, 0.5, resourceIds);
        verify(rerankerUseCase).rerank("opendatajungle", candidates, 5);
    }
}
