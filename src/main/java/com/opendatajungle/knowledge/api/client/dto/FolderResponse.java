package com.opendatajungle.knowledge.api.client.dto;

import com.opendatajungle.knowledge.api.business.model.Folder;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Data
@AllArgsConstructor
public class FolderResponse {
    private UUID id;
    private String name;
    private String path;
    private String completePath;
    private UUID parentId;
    private List<UUID> groupIds;
    private UUID createdByUserId;
    private Instant createdAt;
    private Instant updatedAt;

    public static FolderResponse toResponse(Folder folder) {
        return new FolderResponse(
                folder.getId(),
                folder.getName(),
                folder.getPath(),
                folder.getCompletePath(),
                folder.getParentId(),
                folder.getGroupIds(),
                folder.getCreatedByUserId(),
                folder.getCreatedAt(),
                folder.getUpdatedAt()
        );
    }
}
