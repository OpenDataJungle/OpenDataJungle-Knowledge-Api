package com.opendatajungle.knowledge.api.infra.repository;

import com.opendatajungle.knowledge.api.infra.entity.FolderEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface FolderJpaRepository extends JpaRepository<FolderEntity, UUID> {
    boolean existsByCompletePath(String completePath);
    Optional<FolderEntity> findByCompletePath(String path);

    @Query(value = "SELECT f.* FROM knowledge.folder f WHERE starts_with(f.complete_path, :prefix)",
            nativeQuery = true)
    List<FolderEntity> findAllByCompletePathPrefix(@Param("prefix") String prefix);

    @Query(value = """
        -- Follows parent_id, not complete_path: this is what the delete cascade follows
        WITH RECURSIVE descendant AS (
            SELECT f.id
            FROM knowledge.folder f
            WHERE f.parent_id = :folderId
            UNION
            SELECT f.id
            FROM descendant d
            INNER JOIN knowledge.folder f ON f.parent_id = d.id
        )
        SELECT EXISTS (
            SELECT 1 FROM descendant d
            WHERE NOT EXISTS (
                SELECT 1 FROM knowledge.folder_group fg
                WHERE fg.folder_id = d.id AND fg.group_id IN (:groupIds)
            )
        )
        """, nativeQuery = true)
    boolean existsDescendantOutsideGroups(@Param("folderId") UUID folderId, @Param("groupIds") List<UUID> groupIds);

    @Query(value = """
        SELECT f.*
        FROM knowledge.folder f
        WHERE (
            ((f.complete_path = :personalFolderPath
                OR starts_with(f.complete_path, :personalFolderPath || '/'))
                AND f.created_by_user_id = :userId)
            OR f.id IN (
                SELECT fg.folder_id FROM knowledge.folder_group fg
                INNER JOIN reference_data.group_users gu ON fg.group_id = gu.group_id AND gu.user_id = :userId
                INNER JOIN reference_data.permissions p ON gu.permission_id = p.id AND p.can_read = true
            )
        )
        ORDER BY f.id
        """, nativeQuery = true)
    List<FolderEntity> findAllWithAccessControl(@Param("userId") UUID userId,
                                                @Param("personalFolderPath") String personalFolderPath);

    @Query(value = """
        WITH RECURSIVE accessible AS MATERIALIZED (
            SELECT f.*
            FROM knowledge.folder f
            WHERE f.complete_path <> :path
            -- The root already ends with the delimiter
            AND starts_with(f.complete_path, rtrim(:path, '/') || '/')
            AND (
                ((f.complete_path = :personalFolderPath
                    OR starts_with(f.complete_path, :personalFolderPath || '/'))
                    AND f.created_by_user_id = :userId)
                OR f.id IN (
                    SELECT fg.folder_id FROM knowledge.folder_group fg
                    INNER JOIN reference_data.group_users gu ON fg.group_id = gu.group_id AND gu.user_id = :userId
                    INNER JOIN reference_data.permissions p ON gu.permission_id = p.id AND p.can_read = true
                )
            )
        ),
        -- Climbs from each accessible folder, one parent at a time, up to its first accessible ancestor
        ancestor AS (
            SELECT a.id AS folder_id, a.parent_id AS ancestor_id
            FROM accessible a
            -- Not UNION ALL: dropping the pairs already met ends the climb even if parents form a cycle
            UNION
            SELECT an.folder_id, p.parent_id
            FROM ancestor an
            INNER JOIN knowledge.folder p ON p.id = an.ancestor_id
            WHERE NOT EXISTS (SELECT 1 FROM accessible a WHERE a.id = an.ancestor_id)
        )
        SELECT f.*
        FROM accessible f
        -- Keeps the topmost folders only: those without any accessible ancestor under the path
        WHERE NOT EXISTS (
            SELECT 1 FROM ancestor an
            INNER JOIN accessible a ON a.id = an.ancestor_id
            WHERE an.folder_id = f.id
        )
        ORDER BY f.complete_path
        """, nativeQuery = true)
    List<FolderEntity> findAllRootsWithAccessControl(@Param("path") String path,
                                                     @Param("userId") UUID userId,
                                                     @Param("personalFolderPath") String personalFolderPath);

    @Query(value = """
        SELECT f.*
        FROM knowledge.folder f
        WHERE f.id = :folderId
        AND (
            ((f.complete_path = :personalFolderPath
                OR starts_with(f.complete_path, :personalFolderPath || '/'))
                AND f.created_by_user_id = :userId)
            OR f.id IN (
                SELECT fg.folder_id FROM knowledge.folder_group fg
                INNER JOIN reference_data.group_users gu ON fg.group_id = gu.group_id AND gu.user_id = :userId
                INNER JOIN reference_data.permissions p ON gu.permission_id = p.id AND p.can_read = true
            )
        )
        """, nativeQuery = true)
    Optional<FolderEntity> findByIdWithAccessControl(@Param("folderId") UUID folderId,
                                                    @Param("userId") UUID userId,
                                                    @Param("personalFolderPath") String personalFolderPath);

    @Query(value = """
        SELECT d.*
        FROM knowledge.folder d
        WHERE d.parent_id = :folderId
        AND (
            ((d.complete_path = :personalFolderPath
                OR starts_with(d.complete_path, :personalFolderPath || '/'))
                AND d.created_by_user_id = :userId)
            OR d.id IN (
                SELECT fg.folder_id FROM knowledge.folder_group fg
                INNER JOIN reference_data.group_users gu ON fg.group_id = gu.group_id AND gu.user_id = :userId
                INNER JOIN reference_data.permissions p ON gu.permission_id = p.id AND p.can_read = true
            )
        )
        ORDER BY d.id
        """, nativeQuery = true)
    List<FolderEntity> findAllChildrenWithAccessControl(@Param("folderId") UUID folderId,
                                                       @Param("userId") UUID userId,
                                                       @Param("personalFolderPath") String personalFolderPath);
}
