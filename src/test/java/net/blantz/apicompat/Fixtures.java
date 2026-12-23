/*
 * Copyright 2026 Brian Lantz
 * SPDX-License-Identifier: Apache-2.0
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
