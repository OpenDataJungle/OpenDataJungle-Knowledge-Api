package com.opendatajungle.knowledge.api.business.service.impl;

import com.opendatajungle.commons.business.exception.NotFoundException;
import com.opendatajungle.commons.business.exception.ParamException;
import com.opendatajungle.commons.util.CollectionUtils;
import com.opendatajungle.knowledge.api.business.model.Folder;
import com.opendatajungle.knowledge.api.business.repository.FolderRepository;
import com.opendatajungle.knowledge.api.business.service.FolderUseCase;
import com.opendatajungle.knowledge.api.business.service.ReferenceDataUseCase;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public class FolderService implements FolderUseCase {

    private final FolderRepository folderRepository;
    private final ReferenceDataUseCase referenceDataUseCase;

    public FolderService(FolderRepository folderRepository, ReferenceDataUseCase referenceDataUseCase) {
        this.folderRepository = folderRepository;
        this.referenceDataUseCase = referenceDataUseCase;
    }

    @Override
    public Folder create(Folder folder) {
        validateFolderNotPersonalFolders(folder);
        UUID parentFolderId = resolveParentFolderId(folder.getPath());
        validateParentWriteAccess(folder.getPath(), parentFolderId);
        List<UUID> parentGroupIds = folderRepository.getFolderGroupsIdByCompletePath(folder.getPath());
        validateNewGroupPermissions(folder, parentGroupIds);
        validateCompletePathAvailable(folder);

        folder.attachTo(parentFolderId, folder.groupIdsOr(parentGroupIds), referenceDataUseCase.getCurrentUserId());
        return folderRepository.save(folder);
    }

    @Override
    public Folder getById(UUID folderId) {
        return folderRepository.findByIdWithAccessControl(folderId)
                .orElseThrow(() -> new NotFoundException("Folder", folderId.toString()));
    }

    @Override
    public List<Folder> listAll() {
        return folderRepository.findAllWithAccessControl();
    }

    @Override
    public List<Folder> listRoots(String path) {
        return folderRepository.findAllRootsWithAccessControl(Folder.normalizePath(path));
    }

    @Override
    public List<Folder> findAllChildren(UUID folderId) {
        if (folderRepository.findByIdWithAccessControl(folderId).isEmpty()) {
            throw new NotFoundException("Folder", folderId.toString());
        }
        return folderRepository.findAllChildrenWithAccessControl(folderId);
    }

    @Override
    public Folder update(Folder folder) {
        validateWriteAccess(folder.getId());
        Folder existingFolder = findFolder(folder.getId());
        validateReservedPaths(folder, existingFolder);
        validateNotMovedIntoItself(folder, existingFolder);
        validateNotEnteringAPersonalSpace(folder, existingFolder);
        UUID parentFolderId = parentFolderIdOf(folder, existingFolder);
        validateNewParentWriteAccess(folder, existingFolder, parentFolderId);
        validateFolderNotAlreadyExists(folder, existingFolder);
        List<UUID> parentGroupIds = folderRepository.getFolderGroupsIdByCompletePath(folder.getPath());
        folder.attachTo(
                parentFolderId,
                folder.getGroupIdsOr(existingFolder.groupIdsOr(parentGroupIds)),
                existingFolder.getCreatedByUserId());
        validateNewGroupPermissions(folder, existingFolder.getGroupIds());

        List<Folder> descendants = folderRepository.findAllDescendants(existingFolder.getCompletePath());
        existingFolder.update(folder, descendants);
        return folderRepository.saveWithDescendants(existingFolder, descendants);
    }

    private Folder findFolder(final UUID folderId) {
        return folderRepository.findById(folderId)
                .orElseThrow(() -> new NotFoundException("Folder", folderId.toString()));
    }

    private UUID parentFolderIdOf(final Folder folder, final Folder existing) {
        return existing.getPath().equals(folder.getPath())
                ? existing.getParentId()
                : resolveParentFolderId(folder.getPath());
    }

    private void validateNewParentWriteAccess(final Folder folder, final Folder existing, final UUID parentFolderId) {
        if (!existing.getPath().equals(folder.getPath())) {
            validateParentWriteAccess(folder.getPath(), parentFolderId);
        }
    }

    private void validateNewGroupPermissions(final Folder folder, final List<UUID> alreadyGrantedGroupIds) {
        List<UUID> newGroupIds = CollectionUtils.emptyIfNull(folder.getGroupIds()).stream()
                .filter(groupId -> !CollectionUtils.emptyIfNull(alreadyGrantedGroupIds).contains(groupId))
                .toList();

        if (CollectionUtils.isNotEmpty(newGroupIds) && !referenceDataUseCase.hasCurrentUserWriteGroupAccess(newGroupIds)) {
            throw new ParamException("FOLDER_GROUP_ACCESS_DENIED", "Current user does not have write access to the specified group", "groupId");
        }
    }

    private void validateReservedPaths(final Folder folder, final Folder existing) {
        if (existing.getCompletePath().equals(folder.getCompletePath())) {
            return;
        }

        if (existing.isRootOrPersonalFolder()) {
            throw new ParamException("FOLDER_PATH_RESERVED",
                    "The root and personal folders cannot be moved or renamed", "path");
        }

        validateFolderNotPersonalFolders(folder);
    }

    private void validateFolderNotPersonalFolders(final Folder folder) {
        if (Folder.isReservedForPersonalFolders(folder.getCompletePath())) {
            throw new ParamException("FOLDER_PATH_RESERVED",
                    "The namespace rooting personal folders is reserved", "path");
        }
    }

    private void validateNotEnteringAPersonalSpace(final Folder folder, final Folder existing) {
        if (folder.isInPersonalSpace() && !existing.isInPersonalSpace()) {
            throw new ParamException("FOLDER_PATH_RESERVED",
                    "A folder cannot be moved into a personal space", "path");
        }
    }

    /**
     * A folder cannot become its own descendant.
     */
    private void validateNotMovedIntoItself(final Folder folder, final Folder existing) {
        if (existing.getCompletePath().equals(folder.getCompletePath())) {
            return;
        }

        if (folder.isWithin(existing)) {
            throw new ParamException("FOLDER_PATH_INTO_ITSELF",
                    "A folder cannot be moved under itself or one of its descendants", "path");
        }
    }

    private void validateFolderNotAlreadyExists(final Folder folder, final Folder existing) {
        if (!existing.getCompletePath().equals(folder.getCompletePath())) {
            validateCompletePathAvailable(folder);
        }
    }

    private void validateCompletePathAvailable(final Folder folder) {
        if (folderRepository.existsByCompletePath(folder.getCompletePath())) {
            throw new ParamException("FOLDER_PATH_EXISTS", "A folder with path '" + folder.getCompletePath() + "' already exists", "path");
        }
    }

    /**
     * Resolves the parent folder for a given path, requiring it to exist.
     */
    private UUID resolveParentFolderId(String path) {
        return folderRepository.findFolderIdByCompletePath(path)
                .orElseThrow(() -> new NotFoundException("Folder", path));
    }

    private void validateParentWriteAccess(final String path, final UUID parentFolderId) {
        if (!folderRepository.hasCurrentUserWriteAccess(parentFolderId)) {
            throw new NotFoundException("Folder", path);
        }
    }

    private void validateWriteAccess(final UUID folderId) {
        if (!folderRepository.hasCurrentUserWriteAccess(folderId)) {
            throw new NotFoundException("Folder", folderId.toString());
        }
    }

    @Override
    public void delete(UUID folderId) {
        validateWriteAccess(folderId);
        Folder folder = findFolder(folderId);

        if (folder.isRootOrPersonalFolder()) {
            throw new ParamException("FOLDER_PATH_RESERVED", "The root and personal folders cannot be deleted", "id");
        }

        validateDescendantsWriteAccess(folder);
        folderRepository.deleteById(folderId);
    }

    private void validateDescendantsWriteAccess(final Folder folder) {
        if (!folder.isInPersonalSpace() && !folderRepository.hasCurrentUserWriteAccessToDescendants(folder.getId())) {
            throw new ParamException("FOLDER_CONTENT_ACCESS_DENIED",
                    "The folder cannot be deleted: current user does not have write access to all of its content", "id");
        }
    }

    @Override
    public Folder getOrCreateDefaultFolder() {
        UUID ownerUserId = referenceDataUseCase.getCurrentUserId();

        String completePath = Folder.personalPathOf(ownerUserId);
        Optional<Folder> folder = folderRepository.findByCompletePath(completePath);
        if (folder.isPresent()) {
            return folder.get();
        }

        Folder personalFolder = new Folder(ownerUserId.toString(), Folder.PERSONAL_FOLDERS_PATH, List.of(), ownerUserId);
        personalFolder.attachTo(personalFoldersNamespaceId(), List.of(), ownerUserId);
        return folderRepository.save(personalFolder);
    }

    private UUID personalFoldersNamespaceId() {
        return folderRepository.findFolderIdByCompletePath(Folder.PERSONAL_FOLDERS_PATH)
                .orElseThrow(() -> new IllegalStateException(
                        "The folder namespace '" + Folder.PERSONAL_FOLDERS_PATH + "' is missing"));
    }

    @Override
    public boolean hasCurrentUserWriteAccess(UUID folderId) {
        return folderRepository.hasCurrentUserWriteAccess(folderId);
    }
}
