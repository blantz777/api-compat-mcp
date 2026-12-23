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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.tools.ToolProvider;

/** Compiles small sources for tests, so the comparison is tried on what javac really writes. */
final class Compiled {

  private static final Pattern TYPE =
      Pattern.compile("(?:class|interface|enum|record|@interface)\\s+(\\w+)");

  private Compiled() {}

  /**
   * Compiles sources of package {@code lib}.
   *
   * @param folder an empty folder to work in
   * @param sources one compilation unit each, without the package line; the file is named after the
   *     first type declared
   * @return the folder of classes
   */
  static Path classes(final Path folder, final String... sources) throws IOException {
    final Path src = Files.createDirectories(folder.resolve("src/lib"));
    final Path out = Files.createDirectories(folder.resolve("classes"));
    final List<String> arguments = new ArrayList<>(List.of("-d", out.toString(), "-nowarn"));
    for (final String source : sources) {
      final Matcher type = TYPE.matcher(source);
      assertThat(type.find()).as("a type in: " + source).isTrue();
      final Path file = src.resolve(type.group(1) + ".java");
      Files.writeString(file, "package lib;\n" + source);
      arguments.add(file.toString());
    }
    assertThat(
            ToolProvider.getSystemJavaCompiler()
                .run(null, null, null, arguments.toArray(String[]::new)))
        .as("javac's exit code")
        .isZero();
    return out;
  }

  /**
   * Compiles sources and reads their API.
   *
   * @param folder an empty folder to work in
   * @param sources as for {@link #classes}
   * @return the public and protected types
   */
  static Map<String, ApiType> api(final Path folder, final String... sources) throws IOException {
    return ApiReader.read(List.of(classes(folder, sources)));
  }
}
