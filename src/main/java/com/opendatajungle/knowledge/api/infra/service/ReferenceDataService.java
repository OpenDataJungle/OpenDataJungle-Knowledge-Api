package com.opendatajungle.knowledge.api.infra.service;

import com.opendatajungle.commons.util.CollectionUtils;
import com.opendatajungle.knowledge.api.business.service.ReferenceDataUseCase;
import com.opendatajungle.knowledge.api.infra.repository.ReferenceDataRepository;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
public class ReferenceDataService implements ReferenceDataUseCase {
    private final ReferenceDataRepository referenceDataRepository;

    public ReferenceDataService(ReferenceDataRepository referenceDataRepository) {
        this.referenceDataRepository = referenceDataRepository;
    }

    /**
     * Checks if the current user has write access to the specified groups.
     * @param groupIds the list of group IDs to check access for
     * @return true if the current user has write access to all specified groups, false otherwise or if the group list is empty
     */
    @Override
    public boolean hasCurrentUserWriteGroupAccess(final List<UUID> groupIds) {
        if (CollectionUtils.isEmpty(groupIds)) {
            return false;
        }
        return referenceDataRepository.hasGroupWriteAccess(groupIds);
    }

    @Override
    public UUID getCurrentUserId() {
        return referenceDataRepository.getCurrentUserId();
    }
}
