package com.opendatajungle.knowledge.api.infra.repository;

import com.opendatajungle.knowledge.api.business.model.ResourceStatus;
import com.opendatajungle.knowledge.api.infra.entity.ResourceEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface ResourceJpaRepository extends JpaRepository<ResourceEntity, UUID> {

    @Query(value = """
        SELECT r.*
        FROM knowledge.resource r
        INNER JOIN knowledge.folder f ON r.folder_id = f.id
        WHERE (:id IS NULL OR r.id = CAST(:id AS uuid))
        AND (:status IS NULL OR r.status = :status)
        AND (:searchName IS NULL OR r.name LIKE :searchName)
        AND (:completePath IS NULL OR f.complete_path = :completePath)
        AND ( -- Security check: a resource is reached only through its folder, via the groups
              -- attached to that folder. Having created the resource or the folder grants nothing,
              -- except in the personal space of the caller, which carries no group of its own.
            ((f.complete_path = :personalFolderPath
                OR starts_with(f.complete_path, :personalFolderPath || '/'))
                AND f.created_by_user_id = :userId)
            OR f.id IN (
                SELECT fg.folder_id FROM knowledge.folder_group fg
                INNER JOIN reference_data.group_users gu ON fg.group_id = gu.group_id AND gu.user_id = :userId
                INNER JOIN reference_data.permissions p ON gu.permission_id = p.id AND p.can_read = true
            )
        )
        ORDER BY r.id, r.created_at DESC
        """, nativeQuery = true)
    List<ResourceEntity> findWithAccessControl(
            @Param("id") String id,
            @Param("status") String status,
            @Param("searchName") String searchName,
            @Param("completePath") String completePath,
            @Param("userId") UUID userId,
            @Param("personalFolderPath") String personalFolderPath
    );

    @Modifying
    @Query("UPDATE ResourceEntity r SET r.status = :status WHERE r.id = :id")
    void updateStatus(@Param("id") UUID id, @Param("status") ResourceStatus status);
}
