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
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ApiDiffTest {

  @TempDir private Path dir;
  private int run;

  /** Compiles both versions and returns each difference as {@code level where: text}. */
  private List<String> diff(final String[] before, final String[] after) throws IOException {
    run++;
    return ApiDiff.diff(
            Compiled.api(dir.resolve(run + "a"), before),
            Compiled.api(dir.resolve(run + "b"), after))
        .stream()
        .map(f -> f.level().label() + " " + f.where() + ": " + f.text())
        .toList();
  }

  private List<String> diff(final String before, final String after) throws IOException {
    return diff(new String[] {before}, new String[] {after});
  }

  private static String[] of(final String... sources) {
    return sources;
  }

  @Test
  void theSameSourceHasNoDifference() throws IOException {
    final String source =
        "public class A { public static final int N = 1; public int f; protected A() {}"
            + " public String m(int a) throws java.io.IOException { return \"x\" + a; } }";
    assertThat(diff(source, source)).isEmpty();
  }

  @Test
  void aTypeThatIsGoneOrHiddenIsABinaryBreakAndANewOneIsSafe() throws IOException {
    assertThat(
            diff(
                of("public class A {}", "public class B {}", "public class C {}"),
                of("public class A {}", "class B {}", "public class D {}")))
        .containsExactly(
            "binary break B: type removed, or no longer public",
            "binary break C: type removed, or no longer public",
            "safe D: type added");
  }

  @Test
  void aTypeThatChangesKindOrBecomesFinalOrAbstractBreaks() throws IOException {
    assertThat(
            diff(
                of("public class A {}", "public class B {}", "public class C {}"),
                of(
                    "public interface A {}",
                    "public final class B {}",
                    "public abstract class C {}")))
        .containsExactly(
            "binary break A: was a class, now a interface",
            "binary break A.<init>: removed: `public lib.A()`",
            "binary break B: now final: subclasses no longer load",
            "binary break C: now abstract: `new` fails with InstantiationError");
  }

  @Test
  void anInterfaceThatWasAlwaysAbstractIsNotNewlyAbstractAndEnumsAndAnnotationsAreKinds()
      throws IOException {
    assertThat(
            diff(
                of("public interface A {}", "public enum E { X, Y }", "public @interface N {}"),
                of("public interface A {}", "public enum E { X }", "public interface N {}")))
        .containsExactly(
            "binary break E.Y: removed: `public static final lib.E Y`",
            "binary break N: was a annotation, now a interface",
            "binary break N: no longer extends or implements java.lang.annotation.Annotation:"
                + " casts and calls through it fail");
  }

  @Test
  void aNestedTypeIsReadWithTheAccessItsSourceGaveIt() throws IOException {
    assertThat(
            diff(
                "public class A { public static class P {} protected static class Q {}"
                    + " private static class R {} static class S {} }",
                "public class A { protected static class P {} static class Q {}"
                    + " public static class R {} public static class S {} }"))
        .containsExactly(
            "binary break A.P: no longer public",
            "binary break A.P.<init>: less access: `protected lib.A$P()`",
            "binary break A.Q: type removed, or no longer public",
            "safe A.R: type added",
            "safe A.S: type added");
  }

  @Test
  void aDroppedParentBreaksUnlessAnotherParentStillLeadsToIt() throws IOException {
    assertThat(
            diff(
                of(
                    "public class A implements Runnable, java.io.Serializable {"
                        + " public void run() {} }",
                    "public interface Base {}",
                    "public interface Mid extends Base {}",
                    "public abstract class B implements Base, Mid {}"),
                of(
                    "public class A implements Runnable { public void run() {} }",
                    "public interface Base {}",
                    "public interface Mid extends Base {}",
                    "public abstract class B implements Mid {}")))
        .containsExactly(
            "binary break A: no longer extends or implements java.io.Serializable: casts and"
                + " calls through it fail");
  }

  @Test
  void aRemovedMemberBreaksAndAChangedSignatureSaysWhatItIsNow() throws IOException {
    assertThat(
            diff(
                "public class A { public int f; public A(int a) {} public void gone() {}"
                    + " public void wide(String s) {} public void two(int a) {}"
                    + " public void two(String a) {} }",
                "public class A { public A() {} public void wide(CharSequence s) {}"
                    + " public void two(String a) {} public void two(long a) {} }"))
        .containsExactly(
            "binary break A.<init>: signature changed: was `public lib.A(int)`, now"
                + " `public lib.A()` (callers must be rebuilt, and may need editing)",
            "binary break A.f: removed: `public int f`",
            "binary break A.gone: removed: `public void gone()`",
            "binary break A.two: signature changed: was `public void two(int)`, now"
                + " `public void two(long)` (callers must be rebuilt, and may need editing)",
            "binary break A.wide: signature changed: was `public void wide(java.lang.String)`,"
                + " now `public void wide(java.lang.CharSequence)` (callers must be rebuilt, and"
                + " may need editing)",
            "safe A.two: added `public void two(long)`");
  }

  @Test
  void aMemberMovedToAParentInTheLibraryStillLinks() throws IOException {
    assertThat(
            diff(
                of(
                    "public class Base { public Base() {} }",
                    "public class A extends Base { public A() {} public int m() { return 1; }"
                        + " public static int s() { return 2; } public int f; }"),
                of(
                    "public class Base { public Base() {} public int m() { return 1; }"
                        + " public static int s() { return 2; } public int f; }",
                    "public class A extends Base { public A() {} }")))
        .containsExactly(
            "safe Base.f: added `public int f`",
            "safe Base.m: added `public int m()`",
            "safe Base.s: added `public static int s()`");
  }

  @Test
  void aMemberMovedToAParentIsComparedWithTheParents() throws IOException {
    assertThat(
            diff(
                of(
                    "public class Base { public Base() {} }",
                    "public class A extends Base { public A() {} public int m() { return 1; } }"),
                of(
                    "public class Base { public Base() {} public final int m() { return 2; } }",
                    "public class A extends Base { public A() {} }")))
        .containsExactly(
            "binary break A.m: now final: overriders no longer load: `public final int m()`",
            "behaviour risk A.m: code changed: `public final int m()`",
            "safe Base.m: added `public final int m()`");
  }

  @Test
  void changedModifiersBreak() throws IOException {
    assertThat(
            diff(
                "public abstract class A { public void less() {} public void stat() {}"
                    + " public static void inst() {} public void fin() {} public int field;"
                    + " public void abs() {} protected void more() {} }",
                "public abstract class A { protected void less() {} public static void stat() {}"
                    + " public void inst() {} public final void fin() {}"
                    + " public final int field = 1; public abstract void abs();"
                    + " public void more() {} }"))
        .containsExactly(
            "behaviour risk A.<init>: code changed: `public lib.A()`",
            "binary break A.abs: now abstract: `public abstract void abs()`",
            "binary break A.field: field now final: writers fail: `public final int field = 1`",
            "binary break A.fin: now final: overriders no longer load: `public final void fin()`",
            "binary break A.inst: static changed: callers fail with"
                + " IncompatibleClassChangeError: `public void inst()`",
            "binary break A.less: less access: `protected void less()`",
            "binary break A.stat: static changed: callers fail with"
                + " IncompatibleClassChangeError: `public static void stat()`");
  }

  @Test
  void declaredExceptionsAndGenericsAreSourceBreaks() throws IOException {
    assertThat(
            diff(
                "import java.util.List; public abstract class A {"
                    + " public abstract void more() throws java.io.IOException;"
                    + " public abstract void fewer() throws java.io.IOException, InterruptedException;"
                    + " public abstract List<String> list(); public List<String> f;"
                    + " public abstract void raw(List l); }",
                "import java.util.List; public abstract class A {"
                    + " public abstract void more() throws java.io.IOException, java.sql.SQLException;"
                    + " public abstract void fewer() throws InterruptedException;"
                    + " public abstract List<Object> list(); public List<Integer> f;"
                    + " public abstract void raw(List<String> l); }"))
        .containsExactly(
            "source break A.f: generic types changed: `public java.util.List f` (it links as"
                + " before; callers may not compile)",
            "source break A.fewer: no longer throws java.io.IOException: a caller's catch of a"
                + " checked exception nothing throws does not compile",
            "source break A.list: generic types changed: `public abstract java.util.List list()`"
                + " (it links as before; callers may not compile)",
            "source break A.more: now throws java.sql.SQLException: callers must catch or"
                + " declare it (if it is a checked exception)",
            "source break A.raw: generic types changed: `public abstract void"
                + " raw(java.util.List)` (it links as before; callers may not compile)");
  }

  @Test
  void aConstantsValueAndChangedCodeAreBehaviourRisks() throws IOException {
    final List<Finding> findings =
        ApiDiff.diff(
            Compiled.api(
                dir.resolve("a"),
                "public class A { public static final int N = 1;"
                    + " public static final String S = \"a\"; public static final long SAME = 5L;"
                    + " public static final int WAS = 3;"
                    + " public int m(int a) { return a + 1; } public int same() { return 7; }"
                    + " public Object cast(Object o) { return (String) o; }"
                    + " public abstract static class B { public int was() { return 1; }"
                    + " public abstract int now(); } }"),
            Compiled.api(
                dir.resolve("b"),
                "public class A { public static final int N = 2;"
                    + " public static final String S = \"b\"; public static final long SAME = 5L;"
                    + " public static final int WAS = Integer.parseInt(\"3\");"
                    + " public int m(int a) { return a + 2; } public int same() { return 7; }"
                    + " public Object cast(Object o) { return (Integer) o; }"
                    + " public abstract static class B { public abstract int was();"
                    + " public int now() { return 1; } } }"));
    assertThat(findings.stream().map(f -> f.level().label() + " " + f.where() + ": " + f.text()))
        .containsExactly(
            "behaviour risk A.N: constant changed from 1 to 2: its old value is compiled into"
                + " every caller until that caller is rebuilt",
            "behaviour risk A.S: constant changed from \"a\" to \"b\": its old value is compiled"
                + " into every caller until that caller is rebuilt",
            "behaviour risk A.WAS: constant changed from 3 to null: its old value is compiled"
                + " into every caller until that caller is rebuilt",
            "behaviour risk A.cast: code changed: `public java.lang.Object"
                + " cast(java.lang.Object)`",
            "behaviour risk A.m: code changed: `public int m(int)`",
            "binary break A.B.was: now abstract: `public abstract int was()`");
    assertThat(findings.stream().filter(Finding::constant).map(Finding::member))
        .containsExactly("N", "S", "WAS");
  }

  @Test
  void aLambdaElsewhereInTheClassDoesNotMakeAMethodLookChanged() throws IOException {
    assertThat(
            diff(
                "public class A { public Runnable b() { return () -> System.gc(); } }",
                "public class A { public Runnable a() { return () -> System.exit(1); }"
                    + " public Runnable b() { return () -> System.gc(); } }"))
        .containsExactly("safe A.a: added `public java.lang.Runnable a()`");
  }

  @Test
  void additionsAreSafeExceptANewAbstractMethod() throws IOException {
    assertThat(
            diff(
                of(
                    "public interface I { void old(); }",
                    "public abstract class C { public void old() {} }"),
                of(
                    "public interface I { void old(); void must(); default void may() {}"
                        + " static void util() {} int[][] grid(String... names); }",
                    "public abstract class C { public void old() {} public C(int a) {}"
                        + " protected abstract void must(); public void may() {}"
                        + " public void old(int overload) {} }")))
        .containsExactly(
            "binary break C.<init>: signature changed: was `public lib.C()`, now"
                + " `public lib.C(int)` (callers must be rebuilt, and may need editing)",
            "safe C.may: added `public void may()`",
            "source break C.must: new abstract method `protected abstract void must()`:"
                + " subclasses no longer compile (and fail with AbstractMethodError when it is"
                + " called)",
            "safe C.old: added `public void old(int)`",
            "source break I.grid: new abstract method `public abstract int[][]"
                + " grid(java.lang.String[])`: implementers no longer compile (and fail with"
                + " AbstractMethodError when it is called)",
            "safe I.may: added `public default void may()`",
            "source break I.must: new abstract method `public abstract void must()`:"
                + " implementers no longer compile (and fail with AbstractMethodError when it is"
                + " called)",
            "safe I.util: added `public static void util()`");
  }
}
