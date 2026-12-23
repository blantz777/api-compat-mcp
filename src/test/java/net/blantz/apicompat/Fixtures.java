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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Path;
import java.util.List;

/** Settings and call arguments for tests. */
final class Fixtures {

  private Fixtures() {}

  /** Settings with a workspace and a scratch folder, and nothing else set. */
  static Settings settings(final Path workspace, final Path scratch) {
    return new Settings(
        workspace == null ? "" : workspace.toString(),
        List.of(),
        scratch.toString(),
        "",
        60,
        "",
        "",
        "",
        List.of());
  }

  /** Call arguments from name, value pairs. */
  static JsonNode json(final String... pairs) {
    final ObjectNode node = JsonNodeFactory.instance.objectNode();
    for (int i = 0; i < pairs.length; i += 2) {
      node.put(pairs[i], pairs[i + 1]);
    }
    return node;
  }

  /** Call arguments from name, value pairs. */
  static CallArgs args(final String... pairs) {
    return new CallArgs(json(pairs));
  }
}
