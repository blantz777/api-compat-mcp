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
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The choices {@link Sources} makes, with the programs it would run replaced by a record. */
class SourcesTest {

  @TempDir private Path temp;
  private Path workspace;
  private Path scratch;
  private Path library;
  private final List<String> ran = new ArrayList<>();
  private Function<List<String>, Commands.Result> behaviour;

  @BeforeEach
  void folders() throws IOException {
    final Path dir = temp.toRealPath();
    workspace = Files.createDirectories(dir.resolve("ws"));
    scratch = dir.resolve("scratch");
    library = Files.createDirectories(workspace.resolve("My-Lib"));
    behaviour = command -> new Commands.Result(0, "0123456789abcdef\n");
  }

  private Sources sources(final String composite, final long timeout) {
    final Settings settings =
        new Settings(
            workspace.toString(),
            List.of(),
            scratch.toString(),
            composite,
            timeout,
            "",
            "",
            "",
            List.of());
    final Commands commands =
        (folder, limit, command) -> {
          ran.add(
              folder.getFileName() + " " + limit.toSeconds() + "s: " + String.join(" ", command));
          return behaviour.apply(command);
        };
    return new Sources(
        settings,
        new Places(settings),
        commands,
        new MavenJars(settings, HttpClient.newHttpClient()));
  }

  private Sources sources() {
    return sources("", 77);
  }

  private static Path classes(final Path folder, final String kind) throws IOException {
    return Files.createDirectories(folder.resolve(kind));
  }

  @Test
  void theCheckoutIsBuiltByItsWrapperAndItsClassFoldersFound() throws IOException {
    Files.writeString(library.resolve("gradlew"), "");
    Files.writeString(library.resolve("pom.xml"), "");
    final Path main = classes(library, "build/classes/java/main");
    final Path kotlin = classes(library, "module/build/classes/kotlin/main");
    classes(library, "build/classes/java/test");
    classes(library, "a/b/c/d/e/f/g/build/classes/java/main");
    Files.writeString(library.resolve("build/classes/java/main/A.class"), "");
    final Sources.Side side = sources().current(library, " ");
    assertThat(side.classes()).containsExactly(main, kotlin);
    assertThat(side.label()).isEqualTo("the checkout " + library);
    assertThat(ran).containsExactly("My-Lib 77s: ./gradlew --console=plain -q classes");
  }

  @Test
  void theBuildToolIsChosenFromWhatTheCheckoutHas() throws IOException {
    classes(library, "target/classes");
    for (final String[] step :
        new String[][] {
          {"pom.xml", "mvn -q -DskipTests compile"},
          {"mvnw", "./mvnw -q -DskipTests compile"},
          {"settings.gradle.kts", "gradle --console=plain -q classes"},
        }) {
      Files.writeString(library.resolve(step[0]), "");
      ran.clear();
      assertThat(sources().current(library, "").classes())
          .containsExactly(library.resolve("target/classes"));
      assertThat(ran).containsExactly("My-Lib 77s: " + step[1]);
    }
    for (final String name : new String[] {"build.gradle", "build.gradle.kts", "settings.gradle"}) {
      Files.delete(library.resolve("settings.gradle.kts"));
      Files.writeString(library.resolve(name), "");
      Files.move(library.resolve(name), library.resolve("settings.gradle.kts"));
      Files.writeString(library.resolve(name), "");
      ran.clear();
      sources().current(library, "");
      assertThat(ran).containsExactly("My-Lib 77s: gradle --console=plain -q classes");
      Files.delete(library.resolve(name));
    }
  }

  @Test
  void aLiveCheckoutBesideTheCompositeIsBuiltThere() throws IOException {
    final Path composite = Files.createDirectories(workspace.resolve("cluster-build"));
    Files.writeString(library.resolve("gradlew"), "");
    Files.writeString(composite.resolve("gradlew"), "");
    classes(library, "build/classes/java/main");
    classes(composite, "build/classes/java/main");
    sources(composite.toString(), 5).current(library, "");
    // The composite itself, and a checkout that is not its neighbour, build on their own.
    sources(composite.toString(), 5).current(composite, "");
    final Path nested = Files.createDirectories(library.resolve("nested"));
    Files.writeString(nested.resolve("gradlew"), "");
    classes(nested, "build/classes/java/main");
    sources(composite.toString(), 5).current(nested, "");
    assertThat(ran)
        .containsExactly(
            "cluster-build 5s: ./gradlew --console=plain -q :my-lib:classes",
            "cluster-build 5s: ./gradlew --console=plain -q classes",
            "nested 5s: ./gradlew --console=plain -q classes");
  }

  @Test
  void aCheckoutThatCannotBeBuiltSaysWhy() throws IOException {
    assertThatThrownBy(() -> sources().current(library, ""))
        .isInstanceOf(ApiCompatException.class)
        .hasMessage(
            "No Gradle or Maven build in "
                + library
                + ": give a jar or a folder of classes instead");
    Files.writeString(library.resolve("gradlew"), "");
    assertThatThrownBy(() -> sources().current(library, ""))
        .hasMessage(
            library
                + " was built, but has no build/classes/java/main or build/classes/kotlin/main"
                + " or target/classes");
    behaviour = command -> new Commands.Result(1, "x".repeat(4000) + "\nerror: broken\n");
    assertThatThrownBy(() -> sources().current(library, ""))
        .hasMessageStartingWith(
            library
                + " does not compile (./gradlew --console=plain -q classes in "
                + library
                + "):\nxxx")
        .hasMessageEndingWith("error: broken")
        .satisfies(e -> assertThat(e.getMessage().length()).isLessThan(3000 + 400));
  }

  @Test
  void aSideGivenAsAPathNeedsNoBuildAndNoLibrary() throws IOException {
    final Path jar = Files.writeString(workspace.resolve("lib.jar"), "");
    assertThat(sources().base(null, " " + jar + " "))
        .isEqualTo(new Sources.Side(List.of(jar), jar.toString()));
    assertThat(sources().current(null, jar.toString()))
        .isEqualTo(new Sources.Side(List.of(jar), jar.toString()));
    assertThat(ran).isEmpty();
    assertThatThrownBy(() -> sources().base(null, "/etc/hosts")).hasMessageContaining("outside");
    assertThatThrownBy(() -> sources().base(null, "~/no/such/file/here"))
        .hasMessageStartingWith("There is no ");
  }

  @Test
  void aSideThatNeedsTheRepositoryAsksForTheLibrary() {
    assertThatThrownBy(() -> sources().base(null, ""))
        .isInstanceOf(ApiCompatException.class)
        .hasMessage("Name the library: the commit origin/master is built from its repository");
    assertThatThrownBy(() -> sources().base(null, "v1"))
        .hasMessage("Name the library: the commit v1 is built from its repository");
    assertThatThrownBy(() -> sources().current(null, ""))
        .hasMessage("Name the library: the current side is built from its repository");
    assertThatThrownBy(() -> sources().current(library, " some-branch "))
        .hasMessage("current must be a path or group:artifact:version, not some-branch");
  }

  @Test
  void aPublishedVersionIsFetchedForEitherSide() {
    // No repository is set, so the fetch itself says there is none: the route is what is checked.
    assertThatThrownBy(() -> sources().base(library, "g:a:1")).hasMessage("No jar for g:a:1 ()");
    assertThatThrownBy(() -> sources().current(null, " g:a:2 ")).hasMessage("No jar for g:a:2 ()");
    assertThat(ran).isEmpty();
  }

  @Test
  void anEarlierCommitIsClonedOnceThenFetchedCheckedOutCleanedAndBuilt() throws IOException {
    final String cloneName = "My-Lib-" + Integer.toHexString(library.toString().hashCode());
    final Path clone = scratch.resolve("clones").resolve(cloneName);
    behaviour =
        command -> {
          try {
            if (command.contains("clone")) {
              Files.createDirectories(clone.resolve(".git"));
              Files.writeString(clone.resolve("gradlew"), "");
              Files.createDirectories(clone.resolve("build/classes/java/main"));
            }
          } catch (IOException e) {
            throw new IllegalStateException(e);
          }
          return new Commands.Result(0, "0123456789abcdef\n");
        };
    final Sources.Side side = sources().base(library, "");
    assertThat(side.classes()).containsExactly(clone.resolve("build/classes/java/main"));
    assertThat(side.label()).isEqualTo("origin/master (0123456)");
    assertThat(ran)
        .containsExactly(
            "My-Lib 300s: git rev-parse --verify --quiet origin/master^{commit}",
            "clones 300s: git clone -q --no-hardlinks " + library + " " + clone,
            cloneName + " 300s: git remote set-url --push origin no-push",
            cloneName + " 300s: git fetch -q " + library + " 0123456789abcdef",
            cloneName + " 300s: git checkout -q --force --detach 0123456789abcdef",
            cloneName + " 300s: git clean -qfdx -e .gradle",
            cloneName + " 77s: ./gradlew --console=plain -q classes");
    ran.clear();
    behaviour = command -> new Commands.Result(0, "abc\n");
    assertThat(sources().base(library, " v1.0 ").label()).isEqualTo("v1.0 (abc)");
    assertThat(ran)
        .hasSize(5)
        .startsWith("My-Lib 300s: git rev-parse --verify --quiet v1.0^{commit}")
        .noneMatch(line -> line.contains(" clone "));
  }

  @Test
  void eachGitStepThatFailsSaysWhichAndShowsGitsWords() throws IOException {
    assertThatThrownBy(() -> sources().base(library, "--upload-pack=x"))
        .hasMessage("Not a commit: --upload-pack=x");
    assertThat(ran).isEmpty();
    final String[][] steps = {
      {"rev-parse", "No commit HEAD in " + library},
      {"clone", "Could not clone " + library + ":\ngit said no"},
      {"set-url", "Could not set up "},
      {"fetch", "Could not fetch HEAD:\ngit said no"},
      {"checkout", "Could not check out HEAD:\ngit said no"},
      {"clean", "Could not clean "},
    };
    for (final String[] step : steps) {
      behaviour =
          command -> {
            if (command.contains("clone") && !command.contains(step[0])) {
              try {
                Files.createDirectories(Path.of(command.getLast()).resolve(".git"));
              } catch (IOException e) {
                throw new IllegalStateException(e);
              }
            }
            return command.contains(step[0])
                ? new Commands.Result(128, "git said no\n")
                : new Commands.Result(0, "0123456789abcdef\n");
          };
      assertThatThrownBy(() -> sources().base(library, "HEAD"))
          .as(step[0])
          .isInstanceOf(ApiCompatException.class)
          .hasMessageStartingWith(step[1]);
    }
    // The scratch folder's place is taken by a file: the clone cannot even be made.
    Files.writeString(temp.toRealPath().resolve("file"), "");
    final Settings blocked =
        new Settings(
            workspace.toString(),
            List.of(),
            temp.toRealPath().resolve("file").toString(),
            "",
            1,
            "",
            "",
            "",
            List.of());
    final Sources stuck =
        new Sources(
            blocked,
            new Places(blocked),
            (folder, limit, command) -> new Commands.Result(0, "abc\n"),
            new MavenJars(blocked, HttpClient.newHttpClient()));
    assertThatThrownBy(() -> stuck.base(library, "HEAD"))
        .hasMessage("Could not create " + temp.toRealPath().resolve("file/clones"));
    assertThat(Duration.ofSeconds(1)).isPositive();
  }
}
