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
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Finds where repositories' Java sources use a type or one of its members.
 *
 * <p>A text search: the type's simple name must be in the file, and for a member its name must be
 * on the line as a call, a method reference or a field read. So a same-named method of another type
 * can appear, and a use through reflection cannot.
 */
final class CallSites {

  private static final Set<String> SKIPPED = Set.of("build", "target", "out", "node_modules");
  private static final int LONGEST = 120;

  private CallSites() {}

  /**
   * Searches repositories for uses.
   *
   * @param repos the repositories' folders
   * @param type the type's name, full or simple, a nested type's with {@code $} or a dot
   * @param member the member's name, {@code <init>} for a constructor, {@code null} for any use of
   *     the type
   * @return one line per use: {@code repo/path/File.java:line: the line's text}
   */
  static List<String> find(
      final List<Path> repos, final String type, final @Nullable String member) {
    final String[] names = Finding.simple(type).split("\\.");
    final String last = Pattern.quote(names[names.length - 1]);
    final Pattern file = Pattern.compile("\\b" + Pattern.quote(names[0]) + "\\b");
    final Pattern use;
    if (member == null) {
      use = Pattern.compile("\\b" + last + "\\b");
    } else if ("<init>".equals(member)) {
      // A nested type is often written with its outer type: new Outer.Inner().
      use = Pattern.compile("\\bnew (?:[\\w.]+\\.)?" + last + "\\b|\\b" + last + "::new");
    } else {
      final String name = Pattern.quote(member);
      // A call on anything, a method reference, or the member named through its type.
      use =
          Pattern.compile(
              "\\." + name + "\\s*\\(|::" + name + "\\b|\\b" + last + "\\." + name + "\\b");
    }
    final List<String> uses = new ArrayList<>();
    for (final Path repo : repos) {
      for (final Path source : sources(repo)) {
        final String text = read(source);
        if (file.matcher(text).find()) {
          final String where = repo.getFileName() + "/" + repo.relativize(source);
          final String[] lines = text.split("\n", -1);
          for (int n = 0; n < lines.length; n++) {
            final String line = lines[n].strip();
            if (!(member != null && aside(line)) && use.matcher(line).find()) {
              uses.add(
                  where
                      + ":"
                      + (n + 1)
                      + ": "
                      + line.substring(0, Math.min(LONGEST, line.length())));
            }
          }
        }
      }
    }
    return uses;
  }

  private static boolean aside(final String line) {
    return line.startsWith("import ")
        || line.startsWith("*")
        || line.startsWith("//")
        || line.startsWith("/*");
  }

  private static String read(final Path source) {
    try {
      return new String(Files.readAllBytes(source), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new ApiCompatException("Could not read " + source, e);
    }
  }

  /** A repository's Java files, without build output, dependencies and hidden folders. */
  private static List<Path> sources(final Path repo) {
    final List<Path> sources = new ArrayList<>();
    try {
      Files.walkFileTree(
          repo,
          new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(
                final Path dir, final BasicFileAttributes attrs) {
              final String name = dir.getFileName().toString();
              return !dir.equals(repo) && (name.startsWith(".") || SKIPPED.contains(name))
                  ? FileVisitResult.SKIP_SUBTREE
                  : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(final Path file, final BasicFileAttributes attrs) {
              if (file.getFileName().toString().endsWith(".java")) {
                sources.add(file);
              }
              return FileVisitResult.CONTINUE;
            }
          });
    } catch (IOException e) {
      throw new ApiCompatException("Could not search " + repo, e);
    }
    sources.sort(null);
    return sources;
  }
}
