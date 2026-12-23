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
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * Finds the classes of each side of a comparison: a jar or folder that is already there, a
 * published version fetched from a Maven repository, an earlier commit built in a scratch clone, or
 * the checkout as it is, built where it stands.
 */
final class Sources {

  /** The base when the caller names none: what the dependents were last built against. */
  static final String DEFAULT_BASE = "origin/master";

  private static final String GIT = "git";
  private static final Duration GIT_LIMIT = Duration.ofMinutes(5);
  private static final int TAIL = 3000;
  private static final int DEEPEST = 6;
  private static final List<String> CLASS_FOLDERS =
      List.of("build/classes/java/main", "build/classes/kotlin/main", "target/classes");

  private final Settings settings;
  private final Places places;
  private final Commands commands;
  private final MavenJars jars;

  /**
   * One side of a comparison.
   *
   * @param classes jars and folders of classes
   * @param label what it is, for the report's first line
   */
  record Side(List<Path> classes, String label) {}

  /**
   * Creates the finder.
   *
   * @param settings the scratch folder, the composite build and the build's time limit
   * @param places what a caller's paths may point at
   * @param commands runs git and the builds
   * @param jars fetches published versions
   */
  Sources(
      final Settings settings, final Places places, final Commands commands, final MavenJars jars) {
    this.settings = settings;
    this.places = places;
    this.commands = commands;
    this.jars = jars;
  }

  /**
   * The earlier side.
   *
   * @param library the library's checkout, or {@code null} when the caller named none
   * @param spec a commit, {@code group:artifact:version}, or the path of a jar or folder of
   *     classes; blank for {@value #DEFAULT_BASE}
   * @return the side's classes
   */
  Side base(final @Nullable Path library, final String spec) {
    final String asked = spec.isBlank() ? DEFAULT_BASE : spec.strip();
    Side side = fixed(asked);
    if (side == null) {
      side = commit(needed(library, "the commit " + asked), asked);
    }
    return side;
  }

  /**
   * The later side.
   *
   * @param library the library's checkout, or {@code null} when the caller named none
   * @param spec {@code group:artifact:version} or the path of a jar or folder of classes; blank to
   *     build the checkout as it is, uncommitted work included
   * @return the side's classes
   */
  Side current(final @Nullable Path library, final String spec) {
    Side side;
    if (spec.isBlank()) {
      final Path checkout = needed(library, "the current side");
      side = new Side(build(checkout, true), "the checkout " + checkout);
    } else {
      side = fixed(spec.strip());
      if (side == null) {
        throw new ApiCompatException(
            "current must be a path or group:artifact:version, not " + spec.strip());
      }
    }
    return side;
  }

  private static Path needed(final @Nullable Path library, final String what) {
    if (library == null) {
      throw new ApiCompatException("Name the library: " + what + " is built from its repository");
    }
    return library;
  }

  /** A side that needs no build: a published version or a path; {@code null} for anything else. */
  private @Nullable Side fixed(final String spec) {
    Side side = null;
    if (MavenJars.COORDINATES.matcher(spec).matches()) {
      side = new Side(List.of(jars.fetch(spec)), spec);
    } else if (spec.startsWith("/") || spec.startsWith("~")) {
      final Path path = places.allowed(spec);
      side = new Side(List.of(path), path.toString());
    }
    return side;
  }

  private Side commit(final Path library, final String ref) {
    if (ref.startsWith("-")) {
      throw new ApiCompatException("Not a commit: " + ref);
    }
    final Commands.Result parsed =
        git(library, "rev-parse", "--verify", "--quiet", ref + "^{commit}");
    if (!parsed.ok()) {
      throw new ApiCompatException("No commit " + ref + " in " + library);
    }
    final String sha = parsed.output().strip();
    final Path clones = settings.scratchDir().resolve("clones");
    final Path clone =
        clones.resolve(
            library.getFileName() + "-" + Integer.toHexString(library.toString().hashCode()));
    if (!Files.isDirectory(clone.resolve(".git"))) {
      try {
        Files.createDirectories(clones);
      } catch (IOException e) {
        throw new ApiCompatException("Could not create " + clones, e);
      }
      must(
          git(clones, "clone", "-q", "--no-hardlinks", library.toString(), clone.toString()),
          "Could not clone " + library);
      // The clone is for building only: nothing is ever pushed from it.
      must(
          git(clone, "remote", "set-url", "--push", "origin", "no-push"),
          "Could not set up " + clone);
    }
    must(git(clone, "fetch", "-q", library.toString(), sha), "Could not fetch " + ref);
    must(git(clone, "checkout", "-q", "--force", "--detach", sha), "Could not check out " + ref);
    // Classes of files a later commit deleted must not be read as this commit's.
    must(git(clone, "clean", "-qfdx", "-e", ".gradle"), "Could not clean " + clone);
    return new Side(
        build(clone, false), ref + " (" + sha.substring(0, Math.min(7, sha.length())) + ")");
  }

  private Commands.Result git(final Path folder, final String... arguments) {
    return commands.run(
        folder, GIT_LIMIT, Stream.concat(Stream.of(GIT), Stream.of(arguments)).toList());
  }

  private static void must(final Commands.Result result, final String otherwise) {
    if (!result.ok()) {
      throw new ApiCompatException(otherwise + ":\n" + result.tail(TAIL));
    }
  }

  /**
   * Compiles a checkout with its own build and finds the classes.
   *
   * @param folder the checkout
   * @param live {@code true} for the caller's checkout, which the composite build may compile
   * @return the folders of compiled classes
   */
  private List<Path> build(final Path folder, final boolean live) {
    final Path composite = settings.compositeDir();
    Path where = folder;
    final List<String> command;
    if (live
        && composite != null
        && !composite.equals(folder)
        && Objects.equals(composite.getParent(), folder.getParent())) {
      where = composite;
      command =
          List.of(
              "./gradlew",
              "--console=plain",
              "-q",
              ":" + folder.getFileName().toString().toLowerCase(Locale.ROOT) + ":classes");
    } else if (Files.isRegularFile(folder.resolve("gradlew"))) {
      command = List.of("./gradlew", "--console=plain", "-q", "classes");
    } else if (Stream.of(
            "build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts")
        .anyMatch(name -> Files.isRegularFile(folder.resolve(name)))) {
      command = List.of("gradle", "--console=plain", "-q", "classes");
    } else if (Files.isRegularFile(folder.resolve("mvnw"))) {
      command = List.of("./mvnw", "-q", "-DskipTests", "compile");
    } else if (Files.isRegularFile(folder.resolve("pom.xml"))) {
      command = List.of("mvn", "-q", "-DskipTests", "compile");
    } else {
      throw new ApiCompatException(
          "No Gradle or Maven build in " + folder + ": give a jar or a folder of classes instead");
    }
    must(
        commands.run(where, Duration.ofSeconds(settings.buildTimeoutSeconds()), command),
        folder + " does not compile (" + String.join(" ", command) + " in " + where + ")");
    final List<Path> classes;
    try (Stream<Path> walk = Files.walk(folder, DEEPEST)) {
      classes =
          walk.filter(Files::isDirectory)
              .filter(dir -> CLASS_FOLDERS.stream().anyMatch(dir::endsWith))
              .sorted()
              .toList();
    } catch (IOException e) {
      throw new ApiCompatException("Could not search " + folder, e);
    }
    if (classes.isEmpty()) {
      throw new ApiCompatException(
          folder + " was built, but has no " + String.join(" or ", CLASS_FOLDERS));
    }
    return classes;
  }
}
