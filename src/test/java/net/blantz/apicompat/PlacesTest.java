/*
 * Copyright (C) 2026 Brian Lantz
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
 * PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program. If not, see <https://www.gnu.org/licenses/>.
 */
package net.blantz.apicompat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PlacesTest {

  @TempDir private Path temp;
  private Path dir;
  private Path workspace;
  private Path scratch;
  private Path elsewhere;
  private Places places;

  @BeforeEach
  void folders() throws IOException {
    dir = temp.toRealPath();
    workspace = Files.createDirectories(dir.resolve("ws"));
    scratch = Files.createDirectories(dir.resolve("scratch"));
    elsewhere = Files.createDirectories(dir.resolve("elsewhere"));
    Files.createDirectories(workspace.resolve("Ai-router"));
    Files.createDirectories(workspace.resolve("mcp-api"));
    Files.createDirectories(workspace.resolve("mcpserver"));
    Files.writeString(workspace.resolve("notes"), "a file");
    places = new Places(Fixtures.settings(workspace, scratch));
  }

  @Test
  void aPathInsideTheWorkspaceTheScratchFolderOrAFurtherRootIsAllowed() throws IOException {
    assertThat(places.allowed(workspace.resolve("mcp-api").toString()))
        .isEqualTo(workspace.resolve("mcp-api"));
    assertThat(places.allowed(" " + scratch + " ")).isEqualTo(scratch);
    final Places wider =
        new Places(
            new Settings(
                "",
                List.of(" ", elsewhere.toString()),
                scratch.toString(),
                "",
                1,
                "",
                "",
                "",
                List.of()));
    assertThat(wider.allowed(elsewhere.toString())).isEqualTo(elsewhere);
    assertThatThrownBy(() -> wider.allowed(workspace.toString()))
        .isInstanceOf(ApiCompatException.class);
  }

  @Test
  void aPathOutsideMissingOrRelativeIsRefusedInWords() throws IOException {
    assertThatThrownBy(() -> places.allowed(elsewhere.toString()))
        .isInstanceOf(ApiCompatException.class)
        .hasMessage(
            elsewhere
                + " is outside the folders this server may use"
                + " (APICOMPAT_WORKSPACE, APICOMPAT_ROOTS)");
    assertThatThrownBy(() -> places.allowed(workspace.resolve("nope").toString()))
        .hasMessage("There is no " + workspace.resolve("nope"));
    assertThatThrownBy(() -> places.allowed("mcp-api"))
        .hasMessage("Give an absolute path, not mcp-api");
    // A link inside the workspace that leads out of it is judged by where it leads.
    final Path link = Files.createSymbolicLink(workspace.resolve("link"), elsewhere);
    assertThatThrownBy(() -> places.allowed(link.toString()))
        .hasMessageStartingWith(link + " is outside");
    // A root that does not exist allows nothing and breaks nothing.
    final Places gone = new Places(Fixtures.settings(dir.resolve("gone"), dir.resolve("gone2")));
    assertThatThrownBy(() -> gone.allowed(workspace.toString())).hasMessageContaining("outside");
    assertThat(gone.inWorkspace("mcp-api")).isNull();
  }

  @Test
  void aRepositoryIsNamedByFolderWhateverTheCaseOrByPath() {
    assertThat(places.repo("ai-router")).isEqualTo(workspace.resolve("Ai-router"));
    assertThat(places.repo(" mcp-api ")).isEqualTo(workspace.resolve("mcp-api"));
    assertThat(places.repo(workspace.resolve("mcpserver").toString()))
        .isEqualTo(workspace.resolve("mcpserver"));
    assertThat(places.inWorkspace("notes")).isNull();
    assertThatThrownBy(() -> places.repo("nope"))
        .isInstanceOf(ApiCompatException.class)
        .hasMessage("No repository nope in " + workspace);
    assertThatThrownBy(() -> places.repo("../elsewhere")).hasMessageStartingWith("No repository");
    assertThatThrownBy(() -> places.repo(workspace.resolve("notes").toString()))
        .hasMessage(workspace.resolve("notes") + " is not a folder");
    assertThatThrownBy(() -> places.repo(elsewhere.toString())).hasMessageContaining("outside");
    final Places none = new Places(Fixtures.settings(null, scratch));
    assertThatThrownBy(() -> none.repo("mcp-api"))
        .hasMessage(
            "No repository mcp-api: no workspace is set (APICOMPAT_WORKSPACE), so give its path");
    assertThat(none.inWorkspace("mcp-api")).isNull();
  }

  @Test
  void dependentsAreTheCallersListOrTheWorkspacesOwn() throws IOException {
    final Path library = workspace.resolve("mcp-api");
    assertThat(places.dependents(" ai-router, mcpserver\n" + workspace.resolve("mcp-api"), library))
        .containsExactly(
            workspace.resolve("Ai-router"),
            workspace.resolve("mcpserver"),
            workspace.resolve("mcp-api"));
    // No check-all.sh, no library, no workspace: nothing is known.
    assertThat(places.dependents("", library)).isEmpty();
    final Path checkAll = workspace.resolve("cluster-build/check-all.sh");
    Files.createDirectories(checkAll.getParent());
    Files.writeString(
        checkAll,
        "case \"$1\" in\n"
            + "    mcp-api)            echo mcp-api mcpserver not-here ai-router ;;\n"
            + "    mcpserver)          echo mcpserver ;;\n"
            + "    *) echo \"unknown\" >&2 ;;\n"
            + "esac\n");
    assertThat(places.dependents(" ", library))
        .containsExactly(workspace.resolve("mcpserver"), workspace.resolve("Ai-router"));
    assertThat(places.dependents("", workspace.resolve("mcpserver"))).isEmpty();
    assertThat(places.dependents("", workspace.resolve("Ai-router"))).isEmpty();
    assertThat(places.dependents("", null)).isEmpty();
    assertThat(new Places(Fixtures.settings(null, scratch)).dependents("", library)).isEmpty();
    assertThatThrownBy(() -> places.dependents("nope", library))
        .hasMessageStartingWith("No repository nope");
  }

  @Test
  void aLibrarysLineInCheckAllNamesItsDependents() {
    final String text =
        "  MCP-API)  echo mcp-api a b ;; # note\n  other) echo other c ;;\n  plain line\n";
    assertThat(Places.listed(text, "mcp-api")).containsExactly("a", "b");
    assertThat(Places.listed(text, "other")).containsExactly("c");
    assertThat(Places.listed(text, "none")).isEmpty();
    assertThat(Places.listed("", "mcp-api")).isEmpty();
  }

  @Test
  void aTildeIsTheHomeFolder() {
    final String home = System.getProperty("user.home");
    assertThat(Settings.path("~")).isEqualTo(Path.of(home));
    assertThat(Settings.path(" ~/x/y ")).isEqualTo(Path.of(home, "x", "y"));
    assertThat(Settings.path("~user/x")).isEqualTo(Path.of("~user/x"));
    assertThat(Settings.path("/a/b")).isEqualTo(Path.of("/a/b"));
  }
}
