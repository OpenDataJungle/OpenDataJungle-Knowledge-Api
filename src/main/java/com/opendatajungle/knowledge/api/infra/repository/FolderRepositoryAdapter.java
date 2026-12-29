package com.opendatajungle.knowledge.api.infra.repository;

import com.opendatajungle.commons.business.exception.NotFoundException;
import com.opendatajungle.knowledge.api.business.model.Folder;
import com.opendatajungle.knowledge.api.business.repository.FolderRepository;
import com.opendatajungle.knowledge.api.business.service.ReferenceDataUseCase;
import com.opendatajungle.knowledge.api.infra.entity.FolderEntity;
import com.opendatajungle.knowledge.api.infra.entity.GroupEntity;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Repository
public class FolderRepositoryAdapter implements FolderRepository {
    private final FolderJpaRepository folderJpaRepository;
    private final ReferenceDataUseCase referenceDataUseCase;
    private final ReferenceDataRepository referenceDataRepository;

    public FolderRepositoryAdapter(FolderJpaRepository folderJpaRepository,
                                   final ReferenceDataRepository referenceDataRepository,
                                   final ReferenceDataUseCase referenceDataUseCase) {
        this.referenceDataUseCase = referenceDataUseCase;
        this.folderJpaRepository = folderJpaRepository;
        this.referenceDataRepository = referenceDataRepository;
    }

    @Override
    @Transactional
    public Folder save(Folder folder) {
        FolderEntity entity = FolderEntity.fromDomain(folder);
        entity.setGroups(mapGroupEntities(folder));
        return folderJpaRepository.saveAndFlush(entity).toDomain();
    }

    @Override
    @Transactional
    public Folder saveWithDescendants(Folder folder, List<Folder> descendants) {
        Folder saved = save(folder);
        descendants.forEach(this::save);
        return saved;
    }

    private Set<GroupEntity> mapGroupEntities(final Folder folder) {
        Set<GroupEntity> groups = new HashSet<>();
        Optional.ofNullable(folder.getGroupIds()).orElse(List.of()).stream()
                .map(groupId -> {
                    GroupEntity groupEntity = new GroupEntity();
                    groupEntity.setId(groupId);
                    return groupEntity;
                }).forEach(groups::add);
        return groups;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Folder> findById(UUID id) {
        return folderJpaRepository.findById(id).map(FolderEntity::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Folder> findByCompletePath(String completePath) {
        return folderJpaRepository.findByCompletePath(completePath)
                .map(FolderEntity::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Folder> findByIdWithAccessControl(UUID id) {
        UUID currentUser = currentUser();
        return folderJpaRepository.findByIdWithAccessControl(id, currentUser, Folder.personalPathOf(currentUser))
                .map(FolderEntity::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsById(UUID id) {
        return folderJpaRepository.existsById(id);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsByCompletePath(String completePath) {
        return folderJpaRepository.existsByCompletePath(completePath);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Folder> findAllWithAccessControl() {
        UUID currentUser = currentUser();
        return folderJpaRepository.findAllWithAccessControl(currentUser, Folder.personalPathOf(currentUser)).stream()
                .map(FolderEntity::toDomain)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<Folder> findAllRootsWithAccessControl(String path) {
        UUID currentUser = currentUser();
        return folderJpaRepository.findAllRootsWithAccessControl(path, currentUser, Folder.personalPathOf(currentUser)).stream()
                .map(FolderEntity::toDomain)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<Folder> findAllDescendants(String completePath) {
        return folderJpaRepository.findAllByCompletePathPrefix(completePath + Folder.PATH_DELIMITER).stream()
                .map(FolderEntity::toDomain)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<Folder> findAllChildrenWithAccessControl(UUID folderId) {
        UUID currentUser = currentUser();
        return folderJpaRepository.findAllChildrenWithAccessControl(folderId, currentUser, Folder.personalPathOf(currentUser)).stream()
                .map(FolderEntity::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public void deleteById(UUID id) {
        folderJpaRepository.deleteById(id);
        folderJpaRepository.flush();
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasCurrentUserWriteAccess(UUID folderId) {
        // Both HTTP lookups come before the first query, which is what takes a database connection.
        UUID currentUser = currentUser();
        List<UUID> userGroupWriteAccess = referenceDataRepository.getGroupWriteAccess();

        FolderEntity folder = folderJpaRepository.findById(folderId)
                .orElseThrow(() -> new NotFoundException("Folder", folderId.toString()));

        if (isInPersonalSpaceOf(currentUser, folder)) {
            return true;
        }

        return folder
                .getGroups().stream()
                .map(GroupEntity::getId)
                .anyMatch(userGroupWriteAccess::contains);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasCurrentUserWriteAccessToDescendants(UUID folderId) {
        List<UUID> userGroupWriteAccess = referenceDataRepository.getGroupWriteAccess();
        return !folderJpaRepository.existsDescendantOutsideGroups(folderId, userGroupWriteAccess);
    }

    @Override
    public Optional<UUID> findFolderIdByCompletePath(final String completePath) {
        return folderJpaRepository.findByCompletePath(completePath)
                .map(FolderEntity::getId);
    }

    private boolean isInPersonalSpaceOf(final UUID currentUser, final FolderEntity folder) {
        return currentUser.equals(folder.getCreatedByUserId())
                && Folder.isInPersonalSpaceOf(folder.getCompletePath(), currentUser);
    }

    private UUID currentUser() {
        return referenceDataUseCase.getCurrentUserId();
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> getFolderGroupsIdByCompletePath(final String completePath) {
        return folderJpaRepository.findByCompletePath(completePath)
                .map(FolderEntity::getGroups)
                .map(groups -> groups.stream().map(GroupEntity::getId).toList())
                .orElse(List.of());
    }
}
