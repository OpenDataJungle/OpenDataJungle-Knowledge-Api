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

    @Query("SELECT f FROM FolderEntity f WHERE f.completePath LIKE :prefix ESCAPE '!'")
    List<FolderEntity> findAllByCompletePathPrefix(@Param("prefix") String prefix);

    @Query(value = """
        SELECT f.*
        FROM knowledge.folder f
        WHERE (
            ((f.complete_path = :personalFolderPath
                OR f.complete_path LIKE :personalFolderPath || '/%')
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
        SELECT f.*
        FROM knowledge.folder f
        WHERE f.id = :folderId
        AND (
            ((f.complete_path = :personalFolderPath
                OR f.complete_path LIKE :personalFolderPath || '/%')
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
                OR d.complete_path LIKE :personalFolderPath || '/%')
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
