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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CallSitesTest {

  @TempDir private Path dir;
  private Path app;
  private Path other;

  private static void write(final Path file, final String text) throws IOException {
    Files.createDirectories(file.getParent());
    Files.writeString(file, text);
  }

  @BeforeEach
  void repos() throws IOException {
    app = dir.resolve("app");
    other = dir.resolve("other");
    write(
        app.resolve("src/main/java/x/Use.java"),
        "package x;\n"
            + "import lib.Widget;\n"
            + "// widget.spin() in a comment\n"
            + "/* Widget.MAX in a comment */\n"
            + " * widget.spin() in javadoc\n"
            + "class Use {\n"
            + "  Widget w = new Widget(1);\n"
            + "  int a = w.spin (2) + Widget.MAX;\n"
            + "  Runnable r = w::spin; java.util.function.Supplier<Widget> s = Widget::new;\n"
            + "  int spinning = respin(); // not a use: "
            + "x".repeat(150)
            + "\n"
            + "}\n");
    write(
        app.resolve("module/src/NoWidgets.java"), "class NoWidgets { void spin() { x.spin(); } }");
    write(app.resolve("build/Gen.java"), "class Gen { Widget w = new Widget(1); }");
    write(app.resolve(".hidden/H.java"), "class H { Widget w; }");
    write(app.resolve("node_modules/N.java"), "class N { Widget w; }");
    write(app.resolve("src/notes.txt"), "Widget");
    write(
        other.resolve("B.java"), "class B { Outer.Inner i; Widget.Inner j = new Widget.Inner(); }");
    write(other.resolve("A.java"), "class A { Widget first; }");
  }

  @Test
  void anyUseOfATypeIsFoundInOrderWithoutBuildOutputAndHiddenFolders() {
    assertThat(CallSites.find(List.of(app, other), "lib.Widget", null))
        .containsExactly(
            "app/src/main/java/x/Use.java:2: import lib.Widget;",
            "app/src/main/java/x/Use.java:4: /* Widget.MAX in a comment */",
            "app/src/main/java/x/Use.java:7: Widget w = new Widget(1);",
            "app/src/main/java/x/Use.java:8: int a = w.spin (2) + Widget.MAX;",
            "app/src/main/java/x/Use.java:9: Runnable r = w::spin;"
                + " java.util.function.Supplier<Widget> s = Widget::new;",
            "other/A.java:1: class A { Widget first; }",
            "other/B.java:1: class B { Outer.Inner i; Widget.Inner j = new Widget.Inner(); }");
  }

  @Test
  void aMembersUsesAreCallsReferencesAndReadsThroughTheTypeNotCommentsOrImports() {
    assertThat(CallSites.find(List.of(app), "Widget", "spin"))
        .containsExactly(
            "app/src/main/java/x/Use.java:8: int a = w.spin (2) + Widget.MAX;",
            "app/src/main/java/x/Use.java:9: Runnable r = w::spin;"
                + " java.util.function.Supplier<Widget> s = Widget::new;");
    assertThat(CallSites.find(List.of(app), "lib.Widget", "MAX"))
        .containsExactly("app/src/main/java/x/Use.java:8: int a = w.spin (2) + Widget.MAX;");
    assertThat(CallSites.find(List.of(app), "lib.Widget", "missing")).isEmpty();
    assertThat(CallSites.find(List.of(), "lib.Widget", null)).isEmpty();
  }

  @Test
  void constructorsAreNewAndConstructorReferences() {
    assertThat(CallSites.find(List.of(app), "lib.Widget", "<init>"))
        .containsExactly(
            "app/src/main/java/x/Use.java:7: Widget w = new Widget(1);",
            "app/src/main/java/x/Use.java:9: Runnable r = w::spin;"
                + " java.util.function.Supplier<Widget> s = Widget::new;");
  }

  @Test
  void aNestedTypeIsSearchedByItsOwnNameInFilesThatNameItsOuterType() {
    assertThat(CallSites.find(List.of(other), "lib.Widget$Inner", "<init>"))
        .containsExactly(
            "other/B.java:1: class B { Outer.Inner i; Widget.Inner j = new Widget.Inner(); }");
    assertThat(CallSites.find(List.of(other), "lib.Gone$Inner", null)).isEmpty();
  }

  @Test
  void aLongLineIsCutAndANameIsNotAPattern() throws IOException {
    write(dir.resolve("long/L.java"), "class L { W w; int a = w.go(" + "1".repeat(200) + "); }");
    final List<String> uses = CallSites.find(List.of(dir.resolve("long")), "W", "go");
    assertThat(uses).hasSize(1);
    assertThat(uses.getFirst()).hasSize("long/L.java:1: ".length() + 120).endsWith("1111");
    assertThat(CallSites.find(List.of(dir.resolve("long")), "W", "g.")).isEmpty();
  }
}
