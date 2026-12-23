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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * Turns the names and paths a caller gives into folders and files, and refuses the ones outside the
 * folders this server was given: whoever reaches a tool must not read the whole disk, or have a
 * build run just anywhere.
 */
final class Places {

  private final Settings settings;

  /**
   * Creates the resolver.
   *
   * @param settings the workspace and the further roots
   */
  Places(final Settings settings) {
    this.settings = settings;
  }

  private List<Path> roots() {
    final List<Path> roots = new ArrayList<>();
    final Path workspace = settings.workspaceDir();
    if (workspace != null) {
      roots.add(workspace);
    }
    settings.roots().stream().filter(r -> !r.isBlank()).map(Settings::path).forEach(roots::add);
    roots.add(settings.scratchDir());
    return roots;
  }

  /**
   * A file or folder a caller named by path.
   *
   * @param text an absolute path, or one starting with {@code ~}
   * @return the real path, links followed
   * @throws ApiCompatException when it is not absolute, does not exist or is outside the roots
   */
  Path allowed(final String text) {
    final Path given = Settings.path(text);
    if (!given.isAbsolute()) {
      throw new ApiCompatException("Give an absolute path, not " + text);
    }
    final Path real = real(given);
    if (real == null) {
      throw new ApiCompatException("There is no " + given);
    }
    for (final Path root : roots()) {
      final Path realRoot = real(root);
      if (realRoot != null && real.startsWith(realRoot)) {
        return real;
      }
    }
    throw new ApiCompatException(
        given
            + " is outside the folders this server may use"
            + " (APICOMPAT_WORKSPACE, APICOMPAT_ROOTS)");
  }

  private static @Nullable Path real(final Path path) {
    Path real = null;
    try {
      real = path.toRealPath();
    } catch (IOException e) {
      // What does not exist, or cannot be reached, has no real path: the caller says so.
    }
    return real;
  }

  /**
   * A repository named by its folder in the workspace, whatever the case of its letters.
   *
   * @param name the folder's name
   * @return the folder, or {@code null} when the workspace has none of that name
   */
  @Nullable Path inWorkspace(final String name) {
    final Path workspace = settings.workspaceDir();
    Path found = null;
    if (workspace != null && Files.isDirectory(workspace)) {
      try (Stream<Path> children = Files.list(workspace)) {
        found =
            children
                .filter(Files::isDirectory)
                .filter(child -> child.getFileName().toString().equalsIgnoreCase(name))
                .sorted()
                .findFirst()
                .orElse(null);
      } catch (IOException e) {
        throw new ApiCompatException("Could not list " + workspace, e);
      }
    }
    return found;
  }

  /**
   * A repository a caller named, by path or by its folder's name in the workspace.
   *
   * @param text the path or the name
   * @return the repository's folder
   * @throws ApiCompatException when there is none, or it is outside the roots
   */
  Path repo(final String text) {
    final String stripped = text.strip();
    Path repo;
    if (stripped.startsWith("/") || stripped.startsWith("~")) {
      repo = allowed(stripped);
    } else {
      repo = inWorkspace(stripped);
      if (repo == null) {
        throw new ApiCompatException(
            "No repository "
                + stripped
                + (settings.workspaceDir() == null
                    ? ": no workspace is set (APICOMPAT_WORKSPACE), so give its path"
                    : " in " + settings.workspaceDir()));
      }
    }
    if (!Files.isDirectory(repo)) {
      throw new ApiCompatException(repo + " is not a folder");
    }
    return repo;
  }

  /**
   * The repositories whose sources are searched for uses of a library.
   *
   * @param given the caller's list (names or paths, separated by commas or spaces), or blank
   * @param library the library, or {@code null}; its line in the workspace's {@code
   *     cluster-build/check-all.sh} names its dependents when the caller gave none
   * @return the repositories' folders
   */
  List<Path> dependents(final String given, final @Nullable Path library) {
    final List<Path> repos = new ArrayList<>();
    if (!given.isBlank()) {
      for (final String name : given.strip().split("[,\\s]+")) {
        repos.add(repo(name));
      }
    } else if (library != null && settings.workspaceDir() != null) {
      final Path checkAll = settings.workspaceDir().resolve("cluster-build/check-all.sh");
      if (Files.isRegularFile(checkAll)) {
        final String text;
        try {
          text = Files.readString(checkAll);
        } catch (IOException e) {
          throw new ApiCompatException("Could not read " + checkAll, e);
        }
        for (final String name : listed(text, library.getFileName().toString())) {
          final Path repo = inWorkspace(name);
          if (repo != null) {
            repos.add(repo);
          }
        }
      }
    }
    return repos;
  }

  /**
   * The projects a {@code check-all.sh} checks together with a library.
   *
   * @param checkAll the script's text, with a line such as {@code mcp-api) echo mcp-api a b ;;}
   * @param library the library's name
   * @return the names on its line without the library's own; empty when it has no line
   */
  static List<String> listed(final String checkAll, final String library) {
    final List<String> names = new ArrayList<>();
    for (final String line : checkAll.split("\n")) {
      final String[] halves = line.strip().split("\\)\\s*echo\\s+", 2);
      if (halves.length == 2 && halves[0].equalsIgnoreCase(library)) {
        for (final String name : halves[1].replaceFirst("\\s*;;.*$", "").split("\\s+")) {
          if (!name.equalsIgnoreCase(library)) {
            names.add(name);
          }
        }
      }
    }
    return names;
  }
}
