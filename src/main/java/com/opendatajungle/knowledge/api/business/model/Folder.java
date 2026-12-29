package com.opendatajungle.knowledge.api.business.model;

import com.opendatajungle.commons.business.exception.ParamException;
import com.opendatajungle.commons.util.CollectionUtils;
import com.opendatajungle.commons.util.DateUtils;
import com.opendatajungle.commons.util.StringUtils;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

public class Folder {
    public static final String PATH_DELIMITER = "/";
    public static final String ROOT_PATH = PATH_DELIMITER;
    public static final String PERSONAL_FOLDERS_PATH = ROOT_PATH + "Users";
    private static final Pattern REPEATED_DELIMITERS = Pattern.compile(PATH_DELIMITER + "+");

    private final UUID id;
    private final Instant createdAt;
    private final Instant updatedAt;
    private String name;
    private String path;
    private UUID parentId;
    private List<UUID> groupIds;
    private UUID createdByUserId;

    public Folder(String name, String path, List<UUID> groupIds, UUID createdByUserId) {
        this(null, name, path, groupIds, createdByUserId);
    }

    public Folder(UUID id, String name, String path, List<UUID> groupIds, UUID createdByUserId) {
        this(id, requireValidName(name), path, null, groupIds, createdByUserId, DateUtils.now(), DateUtils.now());
    }

    public Folder(UUID id, String name, String path, UUID parentId, List<UUID> groupIds, UUID createdByUserId,
                  Instant createdAt, Instant updatedAt) {
        this.id = id;
        this.path = requireNormalizedPath(path);
        this.name = isRoot(name, path) ? name : requireValidName(name);
        this.parentId = parentId;
        this.groupIds = groupIds;
        this.createdByUserId = createdByUserId;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        requireNoGroupInPersonalSpace(groupIds);
        if (createdByUserId != null) {
            requireOwnPersonalSpace(createdByUserId);
        }
    }

    private static boolean isRoot(String name, String path) {
        return ROOT_PATH.equals(path) && "".equals(name);
    }

    private static String requireValidName(String name) {
        if (StringUtils.isNullOrBlank(name)) {
            throw new ParamException("FOLDER_PATH_OR_NAME_NULL", "Folder name cannot be null or blank", "name");
        }
        if (name.contains(PATH_DELIMITER)) {
            throw new ParamException("FOLDER_NAME_INVALID", "Folder name cannot contain '" + PATH_DELIMITER + "'", "name");
        }
        return name;
    }

    private static String requireNormalizedPath(String path) {
        if (!isNormalizedPath(path)) {
            throw new ParamException("FOLDER_PATH_INVALID",
                    "Folder path must start with '" + PATH_DELIMITER + "', without trailing or repeated delimiters", "path");
        }
        return path;
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getPath() {
        return path;
    }

    public UUID getCreatedByUserId() {
        return createdByUserId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public String getCompletePath() {
        return path.endsWith(PATH_DELIMITER)
                ? path + name
                : path + PATH_DELIMITER + name;
    }

    public static String normalizePath(String path) {
        if (path == null) {
            return null;
        }

        String normalized = REPEATED_DELIMITERS.matcher(path).replaceAll(PATH_DELIMITER);
        if (!normalized.startsWith(PATH_DELIMITER)) {
            normalized = PATH_DELIMITER + normalized;
        }
        return normalized.length() > PATH_DELIMITER.length() && normalized.endsWith(PATH_DELIMITER)
                ? normalized.substring(0, normalized.length() - PATH_DELIMITER.length())
                : normalized;
    }

    public static boolean isNormalizedPath(String path) {
        return path != null && path.equals(normalizePath(path));
    }

    public static String personalPathOf(UUID userId) {
        return PERSONAL_FOLDERS_PATH + PATH_DELIMITER + userId;
    }

    /**
     * Reserved Path like /Users or /Users/<userId> are reserved for personal folders and cannot be used for group folders.
     * {@code false} if {@code completePath} is {@code null}
     */
    public static boolean isReservedForPersonalFolders(String completePath) {
        if (completePath == null) {
            return false;
        }

        String normalized = normalizePath(completePath);
        if (normalized.equals(PERSONAL_FOLDERS_PATH)) {
            return true;
        }

        String namespacePrefix = PERSONAL_FOLDERS_PATH + PATH_DELIMITER;
        return normalized.startsWith(namespacePrefix)
                && !normalized.substring(namespacePrefix.length()).contains(PATH_DELIMITER);
    }

    public static boolean isInPersonalSpaceOf(String completePath, UUID userId) {
        return isWithin(completePath, personalPathOf(userId));
    }

    /**
     * True when this folder sits at, or anywhere under, the given one.
     */
    public boolean isWithin(Folder ancestor) {
        return isWithin(getCompletePath(), ancestor.getCompletePath());
    }

    private static boolean isWithin(String path, String ancestorPath) {
        return path != null
                && (path.equals(ancestorPath) || path.startsWith(ancestorPath + PATH_DELIMITER));
    }

    public List<UUID> getGroupIdsOr(List<UUID> defaultGroupIds) {
        return groupIds == null ? defaultGroupIds : groupIds;
    }

    public List<UUID> groupIdsOr(List<UUID> defaultGroupIds) {
        return CollectionUtils.isEmpty(groupIds) ? defaultGroupIds : groupIds;
    }

    public void attachTo(UUID parentId, List<UUID> groupIds, UUID createdByUserId) {
        requireNoGroupInPersonalSpace(groupIds);
        requireOwnPersonalSpace(createdByUserId);
        this.parentId = parentId;
        this.groupIds = groupIds;
        this.createdByUserId = createdByUserId;
    }

    public void update(Folder changes, List<Folder> descendants) {
        descendants.forEach(descendant -> descendant.requireWithin(getCompletePath()));
        changes.requireGroupOutsidePersonalSpace();
        descendants.forEach(descendant -> descendant.follow(this, changes));

        name = changes.name;
        path = changes.path;
        parentId = changes.parentId;
        groupIds = changes.groupIds;
    }

    private void follow(Folder ancestor, Folder changes) {
        path = changes.getCompletePath() + path.substring(ancestor.getCompletePath().length());
        requireOwnPersonalSpace(createdByUserId);

        if (isInPersonalSpace()) {
            groupIds = List.of();
        } else if (CollectionUtils.isEmpty(groupIds)) {
            groupIds = changes.groupIds;
        }
    }

    private void requireGroupOutsidePersonalSpace() {
        if (!isInPersonalSpace() && CollectionUtils.isEmpty(groupIds)) {
            throw new ParamException("FOLDER_GROUP_REQUIRED", "A folder outside a personal space must keep at least one group", "groupId");
        }
    }

    private void requireNoGroupInPersonalSpace(List<UUID> groupIds) {
        if (isInPersonalSpace() && CollectionUtils.isNotEmpty(groupIds)) {
            throw new ParamException("FOLDER_GROUP_NOT_ALLOWED", "A folder in a personal space cannot have groups", "groupId");
        }
    }

    private void requireOwnPersonalSpace(UUID creatorId) {
        if (isInPersonalSpace() && !isInPersonalSpaceOf(getCompletePath(), creatorId)) {
            throw new ParamException("FOLDER_CREATOR_NOT_OWNER",
                    "A personal space can only contain folders created by its owner", "path");
        }
    }

    private void requireWithin(String ancestorPath) {
        if (!isWithin(path, ancestorPath)) {
            throw new IllegalStateException("The folder '" + getCompletePath() + "' is not a descendant of '" + ancestorPath + "'");
        }
    }

    public boolean isRootOrPersonalFolder() {
        return ROOT_PATH.equals(getCompletePath()) || isReservedForPersonalFolders(getCompletePath());
    }

    public boolean isInPersonalSpace() {
        return getCompletePath().startsWith(PERSONAL_FOLDERS_PATH + PATH_DELIMITER);
    }

    public UUID getParentId() {
        return parentId;
    }

    public List<UUID> getGroupIds() {
        return groupIds;
    }
}
