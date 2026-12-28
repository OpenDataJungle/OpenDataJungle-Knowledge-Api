package com.opendatajungle.knowledge.api.business.service.impl;

import com.opendatajungle.commons.business.exception.ParamException;
import com.opendatajungle.knowledge.api.business.model.PartialResource;
import com.opendatajungle.knowledge.api.business.repository.VectorStoreRepository;
import com.opendatajungle.knowledge.api.business.service.RerankerUseCase;
import com.opendatajungle.commons.util.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.UUID;

public class VectorizedResourceService {

    public static final int RERANK_CANDIDATE_MULTIPLIER = 3;
    private static final Logger logger = LoggerFactory.getLogger(VectorizedResourceService.class);
    private final VectorStoreRepository vectorRepository;
    private final RerankerUseCase rerankerUseCase;

    public VectorizedResourceService(VectorStoreRepository vectorRepository,
                                     RerankerUseCase rerankerUseCase) {
        this.vectorRepository = vectorRepository;
        this.rerankerUseCase = rerankerUseCase;
    }

    public List<PartialResource> currentUserSearchSimilar(String query, int limit, double minSimilarity, List<UUID> resourceIds) {
        if (!StringUtils.hasText(query)) {
            throw new ParamException("REQUIRED", "Query is required for semantic search", "query");
        }

        logger.info("Semantic search for: {}", StringUtils.sanitizeForLog(query));

        // TODO: Add rerank candidate multiplier to configuration
        int candidatePoolSize = limit * RERANK_CANDIDATE_MULTIPLIER;
        List<PartialResource> candidates = vectorRepository.currentUserSearchSimilar(query, candidatePoolSize, minSimilarity, resourceIds);

        logger.debug("Re-ranking {} candidates down to {} results", candidates.size(), limit);
        return rerankerUseCase.rerank(query, candidates, limit);
    }
}

