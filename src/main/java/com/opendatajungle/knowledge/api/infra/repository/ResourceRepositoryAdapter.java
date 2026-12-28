package com.opendatajungle.knowledge.api.infra.repository;

import com.opendatajungle.commons.business.exception.NotFoundException;
import com.opendatajungle.knowledge.api.business.model.Folder;
import com.opendatajungle.knowledge.api.business.model.Resource;
import com.opendatajungle.knowledge.api.business.model.ResourceStatus;
import com.opendatajungle.knowledge.api.business.repository.ResourceRepository;
import com.opendatajungle.knowledge.api.business.service.ReferenceDataUseCase;
import com.opendatajungle.knowledge.api.infra.entity.ResourceEntity;
import com.opendatajungle.commons.util.DateUtils;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class ResourceRepositoryAdapter implements ResourceRepository {
    private final ResourceJpaRepository jpaRepository;
    private final ReferenceDataUseCase referenceDataUseCase;

    public ResourceRepositoryAdapter(ResourceJpaRepository jpaRepository,
                                     ReferenceDataUseCase referenceDataUseCase) {
        this.jpaRepository = jpaRepository;
        this.referenceDataUseCase = referenceDataUseCase;
    }

    @Override
    @Transactional
    public Resource save(Resource resource) {
        return jpaRepository.saveAndFlush(ResourceEntity.fromDomain(resource)).toDomain();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Resource> findByIdWithAccessControl(UUID id) {
        List<Resource> resources = findWithAccessControl(id.toString(), null, null, null);
        if (resources.size() > 1) {
            throw new IllegalStateException("Several resources share the id '" + id + "'");
        }
        return resources.stream().findFirst();
    }

    @Override
    @Transactional(readOnly = true)
    public List<Resource> findAllWithAccessControl() {
        return findWithAccessControl(null, null, null, null);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Resource> findByStatusWithAccessControl(ResourceStatus status) {
        return findWithAccessControl(null, status.name(), null, null);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Resource> searchWithAccessControl(String name, String path) {
        return findWithAccessControl(null, null, name, path);
    }

    private List<Resource> findWithAccessControl(String id, String status, String name, String completePath) {
        UUID currentUser = currentUser();
        return jpaRepository.findWithAccessControl(id, status, name, completePath,
                        currentUser, Folder.personalPathOf(currentUser)).stream()
                .map(ResourceEntity::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public void deleteById(UUID id) {
        jpaRepository.deleteById(id);
        jpaRepository.flush();
    }

    @Override
    @Transactional
    public void updateStatus(Resource resource) {
        jpaRepository.updateStatus(resource.getId(), resource.getStatus());
    }

    @Override
    @Transactional
    public void updateName(UUID id, String newName) {
        ResourceEntity resource = jpaRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Resource", id.toString()));

        resource.setUpdatedAt(DateUtils.now());
        resource.setName(newName);
        jpaRepository.saveAndFlush(resource);
    }

    private UUID currentUser() {
        return referenceDataUseCase.getCurrentUserId();
    }


}
