package com.opendatajungle.knowledge.api.business.model;

import com.opendatajungle.commons.business.exception.ParamException;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FolderTest {

    /**
     * The root is the one folder whose path already ends with the delimiter, and the one with no
     * name, so its complete path is the delimiter alone.
     */
    @ParameterizedTest
    @DisplayName("getCompletePath : Complete path joins parent path and name")
    @CsvSource({
            "/,            '',      /",
            "/,            docs,    /docs",
            "/docs,        notes,   /docs/notes",
            "/Users,       alice,   /Users/alice",
            "/Users/alice, notes,   /Users/alice/notes"
    })
    void getCompletePath_shouldJoinTheParentPathAndTheNameLikeAFilesystem(String path, String name, String expected) {
        // Given
        Folder folder = new Folder(null, name, path, null, List.of(), null, null, null);

        // When & Then
        assertThat(folder.getCompletePath()).isEqualTo(expected);
    }

    @ParameterizedTest
    @DisplayName("normalizePath : Path is normalized to absolute form")
    @CsvSource(nullValues = "NULL", value = {
            "/docs,              /docs",
            "/docs/,             /docs",
            "/docs//notes,       /docs/notes",
            "docs,               /docs",
            "//docs///notes//,   /docs/notes",
            "/,                  /",
            "//,                 /",
            "'',                 /",
            "NULL,               NULL"
    })
    void normalizePath_shouldReduceToTheAbsoluteFormWithoutRepeatedOrTrailingDelimiters(String path, String expected) {
        assertThat(Folder.normalizePath(path)).isEqualTo(expected);
    }

    @ParameterizedTest
    @DisplayName("isReservedForPersonalFolders : Only the personal namespace skeleton is reserved")
    @CsvSource(nullValues = "NULL", value = {
            "/Users,                true",
            "/Users/alice,          true",
            "NULL,                  false",
            "/Users/,               true",
            "/Users/alice/,         true",
            "/Users//alice,         true",
            "Users/alice,           true",
            "/Users/alice/notes,    false",
            "/Users/alice/notes/,   false",
            "/,                     false",
            "/docs,                 false"
    })
    void isReservedForPersonalFolders_shouldCoverTheNamespaceSkeletonOnly(String completePath, boolean expected) {
        assertThat(Folder.isReservedForPersonalFolders(completePath)).isEqualTo(expected);
    }

    @Test
    @DisplayName("personalPathOf : Each user gets a distinct reserved personal path")
    void personalPathOf_shouldGiveEachUserItsOwnPathInsideTheReservedNamespace() {
        // Given
        UUID userId = UUID.randomUUID();
        UUID otherUserId = UUID.randomUUID();

        // When & Then
        assertThat(Folder.personalPathOf(userId)).isNotEqualTo(Folder.personalPathOf(otherUserId));
        assertThat(Folder.isReservedForPersonalFolders(Folder.personalPathOf(userId))).isTrue();
        assertThat(Folder.isInPersonalSpaceOf(Folder.personalPathOf(userId), userId)).isTrue();
        assertThat(Folder.isInPersonalSpaceOf(Folder.personalPathOf(userId), otherUserId)).isFalse();
    }

    @Test
    @DisplayName("isRootOrPersonalFolder : Only root and personal folders are special")
    void isRootOrPersonalFolder_shouldExcludeOrdinaryFolders() {
        // Given
        UUID userId = UUID.randomUUID();

        // When & Then
        assertThat(new Folder(null, "", Folder.ROOT_PATH, null, List.of(), userId, null, null).isRootOrPersonalFolder()).isTrue();
        assertThat(new Folder(userId.toString(), Folder.PERSONAL_FOLDERS_PATH, List.of(), userId).isRootOrPersonalFolder()).isTrue();
        assertThat(new Folder("docs", Folder.ROOT_PATH, List.of(), userId).isRootOrPersonalFolder()).isFalse();
        assertThat(new Folder("docs", Folder.personalPathOf(userId), List.of(), userId).isRootOrPersonalFolder()).isFalse();
    }

    @Test
    @DisplayName("Folder : Personal space only accepts its owner as creator")
    void constructor_shouldOnlyAcceptTheOwnerAsCreator_inAPersonalSpace() {
        // Given
        UUID ownerId = UUID.randomUUID();
        UUID otherId = UUID.randomUUID();
        String personalPath = Folder.personalPathOf(ownerId);

        // When & Then
        assertThatThrownBy(() -> new Folder("docs", personalPath, List.of(), otherId))
                .isInstanceOf(ParamException.class)
                .extracting(e -> ((ParamException) e).getCode())
                .isEqualTo("FOLDER_CREATOR_NOT_OWNER");
    }

    @Test
    @DisplayName("No groups anywhere in a personal space")
    void groups_shouldBeRejected_inAPersonalSpace() {
        // Given
        UUID ownerId = UUID.randomUUID();
        List<UUID> groupIds = List.of(UUID.randomUUID());
        Folder own = new Folder("docs", Folder.personalPathOf(ownerId), List.of(), ownerId);

        // When & Then: the personal folder itself, a folder inside it, and a folder being attached
        assertGroupsAreNotAllowed(() -> new Folder(ownerId.toString(), Folder.PERSONAL_FOLDERS_PATH, groupIds, null));
        assertGroupsAreNotAllowed(() -> new Folder("docs", Folder.personalPathOf(ownerId), groupIds, ownerId));
        assertGroupsAreNotAllowed(() -> own.attachTo(UUID.randomUUID(), groupIds, ownerId));
        assertThat(own.getGroupIds()).isEmpty();
    }

    @ParameterizedTest
    @DisplayName("update : A folder outside a personal space must keep a group")
    @NullAndEmptySource
    void update_shouldFailWithoutChangingAnything_whenNoGroupIsLeftOutsideAPersonalSpace(List<UUID> groupIds) {
        // Given
        UUID groupId = UUID.randomUUID();
        Folder folder = folder("docs", "/team", List.of(groupId));
        Folder child = folder("child", "/team/docs", List.of(groupId));

        // When & Then
        assertThatThrownBy(() -> folder.update(folder("renamed", "/team", groupIds), List.of(child)))
                .isInstanceOf(ParamException.class)
                .extracting(e -> ((ParamException) e).getCode())
                .isEqualTo("FOLDER_GROUP_REQUIRED");
        assertThat(folder.getCompletePath()).isEqualTo("/team/docs");
        assertThat(folder.getGroupIds()).containsExactly(groupId);
        assertThat(child.getCompletePath()).isEqualTo("/team/docs/child");
    }

    @Test
    @DisplayName("update : A folder of a personal space needs no group")
    void update_shouldAcceptNoGroup_inAPersonalSpace() {
        // Given
        UUID ownerId = UUID.randomUUID();
        String personalPath = Folder.personalPathOf(ownerId);
        Folder folder = new Folder("notes", personalPath, List.of(), ownerId);

        // When
        folder.update(new Folder("renamed", personalPath, List.of(), ownerId), List.of());

        // Then
        assertThat(folder.getCompletePath()).isEqualTo(personalPath + "/renamed");
        assertThat(folder.getGroupIds()).isEmpty();
    }

    private static void assertGroupsAreNotAllowed(ThrowingCallable action) {
        assertThatThrownBy(action)
                .isInstanceOf(ParamException.class)
                .extracting(e -> ((ParamException) e).getCode())
                .isEqualTo("FOLDER_GROUP_NOT_ALLOWED");
    }

    @Test
    @DisplayName("attachTo : Attaching to a foreign personal space is refused")
    void attachTo_shouldRejectACreatorWhoDoesNotOwnThePersonalSpace() {
        // Given: a request does not know its creator yet
        Folder request = new Folder("docs", Folder.personalPathOf(UUID.randomUUID()), List.of(), null);

        // Pre-Checks: no creator is set before the attempt, so the final assertion proves nothing was written
        assertThat(request.getCreatedByUserId()).isNull();

        // When & Then
        assertThatThrownBy(() -> request.attachTo(UUID.randomUUID(), List.of(), UUID.randomUUID()))
                .isInstanceOf(ParamException.class)
                .extracting(e -> ((ParamException) e).getCode())
                .isEqualTo("FOLDER_CREATOR_NOT_OWNER");
        assertThat(request.getCreatedByUserId()).isNull();
    }

    @Test
    @DisplayName("update : Move rebases descendant paths and groups")
    void update_shouldKeepTheGroupsOfDescendants_whenMoved() {
        // Given
        UUID groupId = UUID.randomUUID();
        UUID ownGroupId = UUID.randomUUID();
        Folder folder = folder("docs", "/team", List.of(groupId));
        Folder child = folder("child", "/team/docs", List.of(groupId, ownGroupId));
        UUID restrictedGroupId = UUID.randomUUID();
        Folder restricted = folder("restricted", "/team/docs/child", List.of(restrictedGroupId));
        Folder groupless = folder("groupless", "/team/docs", List.of());

        // When
        folder.update(folder("docs", "/other", List.of(groupId)), List.of(child, restricted, groupless));

        // Then
        assertThat(child.getCompletePath()).isEqualTo("/other/docs/child");
        assertThat(restricted.getCompletePath()).isEqualTo("/other/docs/child/restricted");
        assertThat(child.getGroupIds()).containsExactly(groupId, ownGroupId);
        assertThat(groupless.getGroupIds()).containsExactly(groupId);
        assertThat(restricted.getGroupIds()).containsExactly(restrictedGroupId);
    }

    @Test
    @DisplayName("update : Move into own personal space clears child groups")
    void update_shouldRemoveTheGroupsOfDescendants_whenMovedIntoThePersonalSpaceOfTheirCreator() {
        // Given
        UUID ownerId = UUID.randomUUID();
        Folder folder = new Folder("docs", "/team", List.of(UUID.randomUUID()), ownerId);
        Folder child = new Folder("child", "/team/docs", List.of(UUID.randomUUID()), ownerId);

        // When
        folder.update(new Folder("docs", Folder.personalPathOf(ownerId), List.of(), ownerId), List.of(child));

        // Then
        assertThat(child.getCompletePath()).isEqualTo(Folder.personalPathOf(ownerId) + "/docs/child");
        assertThat(child.getGroupIds()).isEmpty();
    }

    @Test
    @DisplayName("update : Move into own personal space cannot capture a foreign descendant")
    void update_shouldFailWithoutChangingAnything_whenADescendantWouldEnterTheForeignPersonalSpaceOfTheMover() {
        // Given: the child was created by somebody else than the owner of the personal space
        UUID ownerId = UUID.randomUUID();
        UUID otherId = UUID.randomUUID();
        Folder folder = new Folder("docs", "/team", List.of(UUID.randomUUID()), ownerId);
        Folder child = new Folder("child", "/team/docs", List.of(UUID.randomUUID()), otherId);

        // Pre-Checks
        assertThat(child.getCreatedByUserId()).isEqualTo(otherId);

        // When & Then
        assertThatThrownBy(() -> folder.update(
                new Folder("docs", Folder.personalPathOf(ownerId), List.of(), ownerId), List.of(child)))
                .isInstanceOf(ParamException.class)
                .extracting(e -> ((ParamException) e).getCode())
                .isEqualTo("FOLDER_CREATOR_NOT_OWNER");
        assertThat(folder.getCompletePath()).isEqualTo("/team/docs");
    }

    @Test
    @DisplayName("update : Rename keeps descendant groups")
    void update_shouldKeepTheGroupsOfDescendants_whenOnlyRenamed() {
        // Given: renaming must not open a restricted folder to the groups of its parent
        UUID restrictedGroupId = UUID.randomUUID();
        Folder folder = folder("docs", "/team", List.of(UUID.randomUUID()));
        Folder restricted = folder("hr", "/team/docs", List.of(restrictedGroupId));

        // When
        folder.update(folder("renamed", "/team", folder.getGroupIds()), List.of(restricted));

        // Then
        assertThat(restricted.getCompletePath()).isEqualTo("/team/renamed/hr");
        assertThat(restricted.getGroupIds()).containsExactly(restrictedGroupId);
    }

    @ParameterizedTest
    @DisplayName("update : Update rejects a non-descendant folder")
    @ValueSource(strings = {"/elsewhere", "/team", "/team/docs-archive"})
    void update_shouldFailWithoutChangingAnything_whenAFolderIsNotADescendant(String unrelatedPath) {
        // Given
        Folder folder = folder("docs", "/team", List.of());
        Folder child = folder("child", "/team/docs", List.of());
        Folder unrelated = folder("notes", unrelatedPath, List.of());

        // When & Then
        assertThatThrownBy(() -> folder.update(folder("renamed", "/team", List.of()), List.of(child, unrelated)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(folder.getCompletePath()).isEqualTo("/team/docs");
        assertThat(child.getCompletePath()).isEqualTo("/team/docs/child");
    }

    private static Folder folder(String name, String path, List<UUID> groupIds) {
        return new Folder(name, path, groupIds, UUID.randomUUID());
    }

    @ParameterizedTest
    @DisplayName("Folder : Non-normalized path is rejected")
    @NullAndEmptySource
    @ValueSource(strings = {"root", "/root/", "//root", "/root//docs", "/Users//"})
    void constructor_shouldRejectAPathNotNormalized(String path) {
        assertConstructorRejects("docs", path, "FOLDER_PATH_INVALID");
    }

    @ParameterizedTest
    @DisplayName("Folder : Blank name is rejected")
    @NullAndEmptySource
    @ValueSource(strings = "  ")
    void constructor_shouldRejectABlankName(String name) {
        // Given & When & Then: at "/" too, since only the stored root may have no name
        assertConstructorRejects(name, "/team", "FOLDER_PATH_OR_NAME_NULL");
        assertConstructorRejects(name, Folder.ROOT_PATH, "FOLDER_PATH_OR_NAME_NULL");
    }

    @Test
    @DisplayName("Folder : Name with a delimiter is rejected")
    void constructor_shouldRejectANameContainingThePathDelimiter() {
        // Given & When & Then: the name would otherwise forge a deeper path than its parent
        assertConstructorRejects("Users/alice", Folder.ROOT_PATH, "FOLDER_NAME_INVALID");
    }

    private static void assertConstructorRejects(String name, String path, String expectedCode) {
        assertThatThrownBy(() -> new Folder(name, path, List.of(), UUID.randomUUID()))
                .isInstanceOf(ParamException.class)
                .extracting(e -> ((ParamException) e).getCode())
                .isEqualTo(expectedCode);
    }
}
