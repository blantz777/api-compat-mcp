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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.List;
import net.blantz.mcp.api.ToolDefinition;
import net.blantz.mcp.api.ToolEffect;
import net.blantz.mcp.api.ToolErrors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The tools from end to end: a real git repository, an earlier commit built in a real scratch
 * clone, and a stand-in {@code gradlew} that compiles with this JDK's javac.
 */
class CompatToolsTest {

  private static final String V1 =
      "package lib;\npublic class Widget {\n  public static final int MAX = 1;\n"
          + "  public Widget(int size) {}\n  public int spin(String how) { return 1; }\n"
          + "  public void stop() {}\n  public int same() { return 3; }\n}\n";
  private static final String V2 =
      "package lib;\npublic class Widget {\n  public static final int MAX = 2;\n"
          + "  public Widget(int size) {}\n  public int spin(CharSequence how) { return 1; }\n"
          + "  public void stop() throws java.io.IOException {}\n  public int same() { return 4; }\n"
          + "  public void added() {}\n}\n";

  @TempDir private Path temp;
  private Path workspace;
  private Path library;
  private CompatTools tools;

  private static void write(final Path file, final String text) throws IOException {
    Files.createDirectories(file.getParent());
    Files.writeString(file, text);
  }

  private void git(final String... arguments) {
    final List<String> command =
        new java.util.ArrayList<>(List.of("git", "-C", library.toString()));
    command.addAll(
        List.of(
            "-c",
            "user.name=Test",
            "-c",
            "user.email=test@example.invalid",
            "-c",
            "commit.gpgsign=false",
            "-c",
            "core.hooksPath=/dev/null"));
    command.addAll(List.of(arguments));
    final Commands.Result result = new Processes().run(library, Duration.ofSeconds(60), command);
    assertThat(result.exit()).as(result.output()).isZero();
  }

  @BeforeEach
  void repository() throws IOException {
    final Path dir = temp.toRealPath();
    workspace = Files.createDirectories(dir.resolve("ws"));
    library = Files.createDirectories(workspace.resolve("widgets"));
    final Path gradlew = library.resolve("gradlew");
    Files.writeString(
        gradlew,
        "#!/bin/sh\nmkdir -p build/classes/java/main\nexec '"
            + System.getProperty("java.home")
            + "/bin/javac' -nowarn -d build/classes/java/main $(find src -name '*.java')\n");
    Files.setPosixFilePermissions(gradlew, PosixFilePermissions.fromString("rwxr-xr-x"));
    write(library.resolve("src/lib/Widget.java"), V1);
    write(library.resolve(".gitignore"), "build/\n");
    git("init", "-q", "-b", "master");
    git("add", ".");
    git("commit", "-q", "-m", "one");
    git("tag", "v1");
    write(
        workspace.resolve("app/src/App.java"),
        "class App {\n  Widget w = new Widget(Widget.MAX);\n  int a = w.spin(\"fast\");\n}\n");
    write(workspace.resolve("quiet/src/Quiet.java"), "class Quiet {}\n");
    write(
        workspace.resolve("cluster-build/check-all.sh"),
        "    widgets) echo widgets app quiet ;;\n");
    final Settings settings = Fixtures.settings(workspace, dir.resolve("scratch"));
    final Places places = new Places(settings);
    tools =
        new CompatTools(
            places,
            new Sources(
                settings,
                places,
                new Processes(),
                new MavenJars(settings, HttpClient.newHttpClient())));
  }

  private ToolDefinition tool(final String name) {
    return tools.all().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow();
  }

  private JsonNode call(final String name, final String... pairs) throws Exception {
    final ArrayNode content = tool(name).executeTool(Fixtures.json(pairs), null);
    assertThat(content).hasSize(1);
    assertThat(content.get(0).path("type").asText()).isEqualTo("text");
    return content.get(0);
  }

  @Test
  void theUncommittedCheckoutIsComparedWithAnEarlierCommitAndEachBreakNamesItsCallSites()
      throws Exception {
    write(library.resolve("src/lib/Widget.java"), V2);
    final JsonNode answer = call("api_compare", "library", "widgets", "base", "v1");
    assertThat(answer.has(ToolErrors.FLAG)).isFalse();
    final List<String> lines = answer.path("text").asText().lines().toList();
    assertThat(lines.getFirst())
        .matches(
            "v1 \\([0-9a-f]{7}\\) against the checkout "
                + java.util.regex.Pattern.quote(library.toString())
                + "; dependents searched: app, quiet");
    assertThat(lines.subList(1, lines.size()))
        .containsExactly(
            "binary break (1)",
            "  Widget.spin: signature changed: was `public int spin(java.lang.String)`, now"
                + " `public int spin(java.lang.CharSequence)` (callers must be rebuilt, and may"
                + " need editing)",
            "      app/src/App.java:3: int a = w.spin(\"fast\");",
            "source break (1)",
            "  Widget.stop: now throws java.io.IOException: callers must catch or declare it (if"
                + " it is a checked exception)",
            "      no use found in app, quiet",
            "behaviour risk (2)",
            "  Widget.MAX: constant changed from 1 to 2: its old value is compiled into every"
                + " caller until that caller is rebuilt",
            "      app/src/App.java:2: Widget w = new Widget(Widget.MAX);",
            "  code changed in: Widget.same",
            "safe (1)",
            "  Widget.added",
            "Verdict: BREAKS_REACH_DEPENDENTS (1 of 2 breaks)");
    // The earlier commit was built in the scratch clone, never in the checkout.
    final Path clones = temp.toRealPath().resolve("scratch/clones");
    try (var list = Files.list(clones)) {
      final Path clone = list.findFirst().orElseThrow();
      assertThat(clone.resolve("src/lib/Widget.java")).hasContent(V1);
      assertThat(
              new Processes()
                  .run(
                      clone,
                      Duration.ofSeconds(30),
                      List.of("git", "remote", "get-url", "--push", "origin"))
                  .output())
          .isEqualTo("no-push\n");
    }
    assertThat(library.resolve("src/lib/Widget.java")).hasContent(V2);
  }

  @Test
  void theVerdictSaysSameCompatibleOrUnused() throws Exception {
    assertThat(call("api_compare", "library", "widgets", "base", "HEAD").path("text").asText())
        .endsWith("; dependents searched: app, quiet\n" + Report.SAME);

    write(
        library.resolve("src/lib/Widget.java"),
        V1.replace("return 3", "return 5").replace("}\n}\n", "}\n  public void extra() {}\n}\n"));
    assertThat(call("api_compare", "library", "widgets", "base", "HEAD").path("text").asText())
        .contains("behaviour risk (1)\n  code changed in: Widget.same\nsafe (1)\n  Widget.extra\n")
        .endsWith("Verdict: COMPATIBLE (no binary or source break)");

    write(library.resolve("src/lib/Widget.java"), V1.replace("  public void stop() {}\n", ""));
    assertThat(call("api_compare", "library", "widgets", "base", "HEAD").path("text").asText())
        .contains(
            "  Widget.stop: removed: `public void stop()`\n      no use found in app, quiet\n")
        .endsWith("Verdict: BREAKS_UNUSED (1 breaks, no use found)");
    assertThat(
            call("api_compare", "library", "widgets", "base", "HEAD", "dependents", "quiet")
                .path("text")
                .asText())
        .contains("; dependents searched: quiet\n");
  }

  @Test
  void twoSidesGivenAsFoldersNeedNoLibraryAndWithoutDependentsTheVerdictSaysSo() throws Exception {
    final Path dir = temp.toRealPath();
    final Path before =
        Compiled.classes(workspace.resolve("before"), "public class A { public void m() {} }");
    final StringBuilder many = new StringBuilder("public class A {");
    for (int i = 0; i < 80; i++) {
      many.append(" public void added").append(i).append("() {}");
    }
    final Path after = Compiled.classes(workspace.resolve("after"), many + " }");
    final String text =
        call("api_compare", "base", before.toString(), "current", after.toString())
            .path("text")
            .asText();
    assertThat(text)
        .startsWith(
            before + " against " + after + "; dependents searched: none\nbinary break (1)\n")
        .contains("  A.m: removed: `public void m()`\n      no use found in any dependent\n")
        .contains("safe (80)\n  A.added0, A.added1, ")
        .contains(" ...\nVerdict")
        .endsWith("Verdict: BREAKS_UNUSED (1 breaks, no use found: no dependents were searched)");
    assertThat(text.lines().filter(l -> l.startsWith("  A.added")).findFirst().orElseThrow())
        .hasSize(2 + 600 + 4);
    assertThat(dir).exists();
  }

  @Test
  void aBreakUsedInManyPlacesListsTheFirstTwelve() throws Exception {
    final StringBuilder app = new StringBuilder("class Many {\n  Widget w;\n");
    for (int i = 0; i < 15; i++) {
      app.append("  int a").append(i).append(" = w.spin(\"x\");\n");
    }
    write(workspace.resolve("app/src/Many.java"), app + "}\n");
    write(library.resolve("src/lib/Widget.java"), V2);
    final List<String> lines =
        call("api_compare", "library", library.toString(), "base", "v1", "dependents", "app")
            .path("text")
            .asText()
            .lines()
            .toList();
    assertThat(lines.stream().filter(l -> l.contains("w.spin("))).hasSize(12);
    assertThat(lines).contains("      ... and 4 more");
    assertThat(lines.getLast()).isEqualTo("Verdict: BREAKS_REACH_DEPENDENTS (1 of 2 breaks)");
  }

  @Test
  void whatCannotBeComparedIsAnErrorTheModelCanRead() throws Exception {
    final JsonNode noLibrary = call("api_compare");
    assertThat(noLibrary.path(ToolErrors.FLAG).asBoolean()).isTrue();
    assertThat(noLibrary.path("text").asText())
        .isEqualTo("Name the library: the commit origin/master is built from its repository");
    assertThat(call("api_compare", "library", "nope").path("text").asText())
        .isEqualTo("No repository nope in " + workspace);
    assertThat(
            call("api_compare", "library", "widgets", "base", "no-such-ref").path("text").asText())
        .isEqualTo("No commit no-such-ref in " + library);
    final Path empty = Files.createDirectories(workspace.resolve("empty"));
    final JsonNode nothing =
        call("api_compare", "base", empty.toString(), "current", empty.toString());
    assertThat(nothing.path(ToolErrors.FLAG).asBoolean()).isTrue();
    assertThat(nothing.path("text").asText()).isEqualTo("No public classes in " + empty);
    final Path one = Compiled.classes(workspace.resolve("one"), "public class A {}");
    assertThat(
            call("api_compare", "base", one.toString(), "current", empty.toString())
                .path("text")
                .asText())
        .isEqualTo("No public classes in " + empty);
    write(library.resolve("src/lib/Widget.java"), "package lib; public class Widget { broken }");
    assertThat(call("api_compare", "library", "widgets", "base", "v1").path("text").asText())
        .startsWith(library + " does not compile (./gradlew --console=plain -q classes in ")
        .contains("Widget.java");
  }

  @Test
  void callersListsTheUsesOfATypeOrAMember() throws Exception {
    final JsonNode spin =
        call("api_callers", "type", "lib.Widget", "member", "spin", "library", "widgets");
    assertThat(spin.has(ToolErrors.FLAG)).isFalse();
    assertThat(spin.path("text").asText())
        .isEqualTo(
            "1 uses of lib.Widget.spin in app, quiet:\n"
                + "app/src/App.java:3: int a = w.spin(\"fast\");");
    assertThat(call("api_callers", "type", "Widget", "dependents", "app").path("text").asText())
        .isEqualTo(
            "1 uses of Widget in app:\napp/src/App.java:2: Widget w = new Widget(Widget.MAX);");
    assertThat(
            call("api_callers", "type", "Widget", "member", "stop", "dependents", "app, quiet")
                .path("text")
                .asText())
        .isEqualTo("No use of Widget.stop found in app, quiet");
    assertThat(call("api_callers", "type", "Gone", "dependents", "quiet").path("text").asText())
        .isEqualTo("No use of Gone found in quiet");
  }

  @Test
  void callersNeedsATypeAndSomewhereToSearch() throws Exception {
    final JsonNode noType = call("api_callers", "dependents", "app");
    assertThat(noType.path(ToolErrors.FLAG).asBoolean()).isTrue();
    assertThat(noType.path("text").asText()).isEqualTo("Missing argument: type");
    final JsonNode nowhere = call("api_callers", "type", "Widget");
    assertThat(nowhere.path(ToolErrors.FLAG).asBoolean()).isTrue();
    assertThat(nowhere.path("text").asText())
        .isEqualTo(
            "Nothing to search: name the dependents, or a library whose dependents the workspace"
                + " lists");
    assertThat(call("api_callers", "type", "Widget", "library", "quiet").path("text").asText())
        .startsWith("Nothing to search");
  }

  @Test
  void theToolsSayWhatTheyTakeAndWhetherTheyOnlyRead() {
    assertThat(tools.all())
        .extracting(ToolDefinition::name)
        .containsExactly("api_compare", "api_callers");
    final ToolDefinition compare = tool("api_compare");
    assertThat(compare.effect()).isEqualTo(ToolEffect.WRITES);
    assertThat(compare.source()).isEqualTo("api-compat");
    assertThat(compare.hasTool("compare the api")).isFalse();
    assertThat(compare.description()).contains("BREAKS_REACH_DEPENDENTS", "binary break");
    assertThat(compare.parameters())
        .extracting(p -> p.name() + (p.optional() ? "?" : ""))
        .containsExactly("library?", "base?", "current?", "dependents?");
    assertThat(compare.parameters().get(1).description()).contains("Default origin/master.");
    final ToolDefinition callers = tool("api_callers");
    assertThat(callers.effect()).isEqualTo(ToolEffect.READS);
    assertThat(callers.source()).isEqualTo("api-compat");
    assertThat(callers.hasTool("who calls")).isFalse();
    assertThat(callers.parameters())
        .extracting(p -> p.name() + (p.optional() ? "?" : ""))
        .containsExactly("type", "member?", "dependents?", "library?");
  }
}
