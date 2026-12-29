package com.opendatajungle.knowledge.api.security;

import com.opendatajungle.knowledge.api.business.model.Folder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

class FolderRootsIT extends AccessControlTestBase {
    @Test
    @DisplayName("listRoots : Only the topmost readable folders under the path are listed, sorted by path")
    void roots_shouldOnlyListTheTopmostReadableFoldersUnderThePath() throws Exception {
        // Given: bob reads the team folders, the root group ones are hidden from him
        joinGroup(TEAM_GROUP_ID, BOB_ID, true, false);
        createFolder(alice(), "A", "/", TEAM_GROUP_ID);
        createFolder(alice(), "B", "/A", ROOT_GROUP_ID);
        createFolder(alice(), "X", "/A/B", TEAM_GROUP_ID);
        // Created before J: the listing is sorted by path, neither by creation nor by name
        createFolder(alice(), "O", "/A", TEAM_GROUP_ID);
        createFolder(alice(), "J", "/A", ROOT_GROUP_ID);
        createFolder(alice(), "L", "/A/J", TEAM_GROUP_ID);
        createFolder(alice(), "Z", "/A/O", TEAM_GROUP_ID);
        // Shares the prefix of /A without being under it
        createFolder(alice(), "AB", "/", TEAM_GROUP_ID);
        createFolder(alice(), "B", "/", ROOT_GROUP_ID);
        createFolder(alice(), "P", "/B", ROOT_GROUP_ID);
        createFolder(alice(), "M", "/B/P", TEAM_GROUP_ID);
        createFolder(alice(), "D", "/B", TEAM_GROUP_ID);
        createFolder(alice(), "EE", "/B/D", TEAM_GROUP_ID);

        // Pre-Checks
        assertThat(idsIn(get(FOLDERS_PATH).with(bob()), "completePath")).containsExactlyInAnyOrder(
                "/A", "/A/B/X", "/A/J/L", "/A/O", "/A/O/Z", "/AB", "/B/D", "/B/D/EE", "/B/P/M");

        // When & Then
        assertThat(rootsUnder("/", bob())).containsExactlyInAnyOrder("/A", "/AB", "/B/D", "/B/P/M");
        assertThat(rootsUnder("/A", bob())).containsExactly("/A/B/X", "/A/J/L", "/A/O");
        assertThat(rootsUnder("/B", bob())).containsExactly("/B/D", "/B/P/M");
        assertThat(rootsUnder("//A", bob())).containsExactly("/A/B/X", "/A/J/L", "/A/O");
        assertThat(rootsUnder("/A/B", bob())).containsExactly("/A/B/X");
        assertThat(rootsUnder("/B/D/EE", bob())).isEmpty();
        assertThat(rootsUnder("/missing", bob())).isEmpty();
        assertThat(idsIn(get(FOLDERS_PATH + "/roots").with(bob()), "completePath"))
                .isEqualTo(rootsUnder("/", bob()));
    }

    @Test
    @DisplayName("listRoots : Wildcard-looking characters in the path match themselves only")
    void roots_shouldNotTreatThePathAsAPattern() throws Exception {
        // Given
        joinGroup(TEAM_GROUP_ID, BOB_ID, true, false);
        for (String name : List.of("a_b", "axb", "c%d", "cxd")) {
            createFolder(alice(), name, "/", TEAM_GROUP_ID);
            createFolder(alice(), "notes", "/" + name, TEAM_GROUP_ID);
        }

        // Pre-Checks
        assertThat(rootsUnder("/axb", bob())).containsExactly("/axb/notes");
        assertThat(rootsUnder("/cxd", bob())).containsExactly("/cxd/notes");

        // When & Then
        assertThat(rootsUnder("/a_b", bob())).containsExactly("/a_b/notes");
        assertThat(rootsUnder("/c%d", bob())).containsExactly("/c%d/notes");
    }

    /**
     * Two concurrent moves may make two folders the parent of each other.
     */
    @Test
    @Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    @DisplayName("listRoots : A cycle between hidden parents does not hang")
    void roots_shouldAnswer_whenHiddenParentsFormACycle() throws Exception {
        // Given
        joinGroup(TEAM_GROUP_ID, BOB_ID, true, false);
        String parentId = createFolder(alice(), "A", "/", ROOT_GROUP_ID);
        String childId = createFolder(alice(), "B", "/A", ROOT_GROUP_ID);
        createFolder(alice(), "C", "/A/B", TEAM_GROUP_ID);
        jdbcTemplate.update("UPDATE knowledge.folder SET parent_id = ?::uuid WHERE id = ?::uuid", childId, parentId);

        // Pre-Checks
        assertThat(childNamesOf(childId)).containsExactlyInAnyOrder("A", "C");
        assertThat(childNamesOf(parentId)).containsExactly("B");

        // When & Then
        assertThat(rootsUnder("/", bob())).containsExactly("/A/B/C");
    }

    @Test
    @DisplayName("listRoots : The caller gets their own personal folder, never the one of another user")
    void roots_shouldListTheOwnPersonalFolderOnly() throws Exception {
        // Given: bob belongs to no group, alice reads the root folder
        openPersonalFolder(alice());
        openPersonalFolder(bob());
        String personalPath = Folder.personalPathOf(BOB_ID);
        createFolder(bob(), "notes", personalPath);

        // Pre-Checks
        assertThat(idsIn(get(FOLDERS_PATH).with(bob()), "completePath"))
                .containsExactlyInAnyOrder(personalPath, personalPath + "/notes");
        assertThat(idsIn(get(FOLDERS_PATH).with(alice()), "completePath")).contains("/");

        // When & Then
        assertThat(rootsUnder("/", bob())).containsExactly(personalPath);
        assertThat(rootsUnder(personalPath, bob())).containsExactly(personalPath + "/notes");
        assertThat(rootsUnder("/", alice())).containsExactly(Folder.personalPathOf(ALICE_ID));
        assertThat(rootsUnder(personalPath, alice())).isEmpty();
    }

    @Test
    @DisplayName("listRoots : A group without read permission grants nothing")
    void roots_shouldBeEmpty_withoutReadPermission() throws Exception {
        // Given
        joinGroup(TEAM_GROUP_ID, BOB_ID, false, true);
        createFolder(alice(), "docs", "/", TEAM_GROUP_ID);

        // Pre-Checks
        assertThat(groupIdsOf(BOB_ID)).containsExactly(TEAM_GROUP_ID);
        assertThat(rootsUnder("/", alice())).containsExactly("/docs");

        // When & Then
        assertThat(rootsUnder("/", bob())).isEmpty();
    }

    private List<String> rootsUnder(String under, RequestPostProcessor user) throws Exception {
        return idsIn(get(FOLDERS_PATH + "/roots").param("under", under).with(user), "completePath");
    }
}
