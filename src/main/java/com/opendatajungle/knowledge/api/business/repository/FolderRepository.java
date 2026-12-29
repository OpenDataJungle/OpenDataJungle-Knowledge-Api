package com.opendatajungle.knowledge.api.business.repository;

import com.opendatajungle.knowledge.api.business.model.Folder;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FolderRepository {

    Folder save(Folder folder);

    Folder saveWithDescendants(Folder folder, List<Folder> descendants);

    Optional<Folder> findById(UUID id);

    Optional<Folder> findByCompletePath(String completePath);

    Optional<Folder> findByIdWithAccessControl(UUID id);

    boolean existsById(UUID id);

    boolean existsByCompletePath(String completePath);

    List<Folder> findAllWithAccessControl();

    List<Folder> findAllRootsWithAccessControl(String path);

    List<Folder> findAllDescendants(String completePath);

    List<Folder> findAllChildrenWithAccessControl(UUID folderId);

    void deleteById(UUID id);

    boolean hasCurrentUserWriteAccess(UUID folderId);

    boolean hasCurrentUserWriteAccessToDescendants(UUID folderId);

    Optional<UUID> findFolderIdByCompletePath(String completePath);

    List<UUID> getFolderGroupsIdByCompletePath(String completePath);
}
