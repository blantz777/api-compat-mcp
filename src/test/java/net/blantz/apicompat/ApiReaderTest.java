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
import java.io.OutputStream;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ApiReaderTest {

  private static final String SOURCE =
      "public class A<T> { public static final String NAME = \"n\"; public static final char C = 'c';"
          + " protected java.util.List<T> items; int hidden; private int secret;"
          + " static { System.gc(); }"
          + " public A() {} A(int a) {} private A(String s) {}"
          + " public <X extends Exception> T get(int[] at, String... more) throws X,"
          + " java.io.IOException { return null; }"
          + " void hiddenMethod() {} private void secretMethod() {}"
          + " public Runnable lambda() { return () -> secretMethod(); } }";

  @TempDir private Path dir;

  @Test
  void onlyPublicAndProtectedTypesAndMembersAreKept() throws IOException {
    final Map<String, ApiType> api =
        Compiled.api(dir, SOURCE, "class Hidden { public void m() {} }", "public interface I {}");
    assertThat(api.keySet()).containsExactly("lib.A", "lib.I");
    final ApiType a = api.get("lib.A");
    assertThat(a.kind()).isEqualTo("class");
    assertThat(a.mods()).containsExactly("public");
    assertThat(a.supers()).isEmpty();
    assertThat(a.is("public")).isTrue();
    assertThat(a.is("final")).isFalse();
    assertThat(a.hasNamed("get")).isTrue();
    assertThat(a.hasNamed("hiddenMethod")).isFalse();
    assertThat(a.members().keySet())
        .containsExactly(
            "<init> ()V",
            "C C",
            "NAME Ljava/lang/String;",
            "get ([I[Ljava/lang/String;)Ljava/lang/Object;",
            "items Ljava/util/List;",
            "lambda ()Ljava/lang/Runnable;");
    assertThat(api.get("lib.I").mods()).containsExactly("public");
    assertThat(api.get("lib.I").kind()).isEqualTo("interface");
  }

  @Test
  void aMemberIsReadWithItsDeclarationExceptionsConstantAndGenerics() throws IOException {
    final Map<String, ApiMember> members = Compiled.api(dir, SOURCE).get("lib.A").members();
    final ApiMember get = members.get("get ([I[Ljava/lang/String;)Ljava/lang/Object;");
    assertThat(get.declaration())
        .isEqualTo(
            "public java.lang.Object get(int[], java.lang.String[]) throws java.io.IOException,"
                + " java.lang.Exception");
    assertThat(get.thrown()).containsExactly("java.io.IOException", "java.lang.Exception");
    assertThat(get.method()).isTrue();
    assertThat(get.is("public")).isTrue();
    assertThat(get.is("static")).isFalse();
    assertThat(get.constant()).isNull();
    assertThat(get.code()).isNotBlank();
    assertThat(get.generics())
        .isEqualTo("<X:Ljava/lang/Exception;>([I[Ljava/lang/String;)TT;^TX;^Ljava/io/IOException;");

    final ApiMember name = members.get("NAME Ljava/lang/String;");
    assertThat(name.declaration()).isEqualTo("public static final java.lang.String NAME = \"n\"");
    assertThat(name.constant()).isEqualTo("\"n\"");
    assertThat(name.method()).isFalse();
    assertThat(name.code()).isNull();
    assertThat(name.generics()).isNull();
    assertThat(name.thrown()).isEmpty();
    assertThat(members.get("C C").constant()).isEqualTo("99");

    final ApiMember items = members.get("items Ljava/util/List;");
    assertThat(items.declaration()).isEqualTo("protected java.util.List items");
    assertThat(items.generics()).isEqualTo("Ljava/util/List<TT;>;");
    assertThat(members.get("<init> ()V").declaration()).isEqualTo("public lib.A()");
    assertThat(members.get("<init> ()V").generics()).isNull();
  }

  @Test
  void parentsAreReadWithoutObject() throws IOException {
    final Map<String, ApiType> api =
        Compiled.api(
            dir,
            "public class A extends Thread implements Runnable, java.io.Serializable {}",
            "public enum E { X }",
            "public abstract class B { public abstract void m(); }");
    assertThat(api.get("lib.A").supers())
        .containsExactly("java.lang.Thread", "java.lang.Runnable", "java.io.Serializable");
    assertThat(api.get("lib.E").kind()).isEqualTo("enum");
    assertThat(api.get("lib.E").mods()).containsExactly("public", "final");
    assertThat(api.get("lib.B").mods()).containsExactly("public", "abstract");
    assertThat(api.get("lib.B").members().get("m ()V").code()).isNull();
  }

  @Test
  void typeNamesReadAsSourceWritesThem() {
    assertThat(ApiReader.typeName(ConstantDescs.CD_int)).isEqualTo("int");
    assertThat(ApiReader.typeName(ConstantDescs.CD_String.arrayType(2)))
        .isEqualTo("java.lang.String[][]");
    assertThat(ApiReader.typeName(ClassDesc.of("NoPackage"))).isEqualTo("NoPackage");
    assertThat(ApiReader.typeName(ClassDesc.of("a.b.Outer$Inner"))).isEqualTo("a.b.Outer$Inner");
  }

  @Test
  void aJarIsReadLikeAFolderWithoutItsMetaInfCopiesAndInfoClasses() throws IOException {
    final Path classes = Compiled.classes(dir, SOURCE, "public interface I {}");
    final Path jar = dir.resolve("lib.jar");
    try (OutputStream out = Files.newOutputStream(jar);
        ZipOutputStream zip = new ZipOutputStream(out)) {
      put(zip, "lib/A.class", Files.readAllBytes(classes.resolve("lib/A.class")));
      put(zip, "BOOT-INF/classes/lib/I.class", Files.readAllBytes(classes.resolve("lib/I.class")));
      put(zip, "META-INF/versions/21/lib/Newer.class", new byte[] {1, 2, 3});
      put(zip, "module-info.class", new byte[] {1});
      put(zip, "lib/package-info.class", new byte[] {1});
      put(zip, "lib/notes.txt", new byte[] {1});
    }
    assertThat(ApiReader.read(List.of(jar)).keySet()).containsExactly("lib.A", "lib.I");
    assertThat(ApiReader.read(List.of(jar, classes)).keySet()).containsExactly("lib.A", "lib.I");
    assertThat(ApiReader.read(List.of())).isEmpty();
  }

  private static void put(final ZipOutputStream zip, final String name, final byte[] bytes)
      throws IOException {
    zip.putNextEntry(new ZipEntry(name));
    zip.write(bytes);
    zip.closeEntry();
  }

  @Test
  void aBrokenClassFileAndAnUnreadablePlaceAreNamed() throws IOException {
    final Path broken = Files.createDirectories(dir.resolve("broken"));
    Files.write(broken.resolve("Bad.class"), new byte[] {1, 2, 3, 4});
    Files.write(broken.resolve("module-info.class"), new byte[] {1});
    Files.write(broken.resolve("package-info.class"), new byte[] {1});
    assertThatThrownBy(() -> ApiReader.read(List.of(broken)))
        .isInstanceOf(ApiCompatException.class)
        .hasMessage(
            "Not a class file Java "
                + Runtime.version().feature()
                + " can read: "
                + broken.resolve("Bad.class"));
    final Path notAJar = dir.resolve("not.jar");
    Files.writeString(notAJar, "text");
    assertThatThrownBy(() -> ApiReader.read(List.of(notAJar)))
        .isInstanceOf(ApiCompatException.class)
        .hasMessage("Could not read the classes in " + notAJar);
  }
}
