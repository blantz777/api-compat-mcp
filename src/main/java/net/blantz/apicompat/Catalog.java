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
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import net.blantz.mcp.api.ToolDefinition;
import net.blantz.mcpserver.config.McpToolProvider;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/** The tools this server offers, and how it introduces itself. */
@Component
public class Catalog implements McpToolProvider {

  private final List<ToolDefinition> tools;

  /**
   * Builds the catalog.
   *
   * @param tools the comparison tools
   */
  Catalog(final CompatTools tools) {
    this.tools = tools.all();
  }

  @Override
  public List<ToolDefinition> toolDefinitions() {
    return tools;
  }

  @Override
  public String mcpServerName() {
    return "api-compat-mcp";
  }

  @Override
  public String mcpServerVersion() {
    return version(Catalog.class.getPackage().getImplementationVersion());
  }

  /**
   * The version to report.
   *
   * @param packaged the version in the jar's manifest, or {@code null} when not run from the jar
   * @return the version, {@code dev} outside the jar
   */
  static String version(final @Nullable String packaged) {
    return packaged == null ? "dev" : packaged;
  }

  @Override
  public ObjectNode buildInitializeResult(final JsonNode requestBody) {
    final ObjectNode result = McpToolProvider.super.buildInitializeResult(requestBody);
    result.put(
        "instructions",
        "Checks a Java library change against the applications already built on it. Run"
            + " api_compare before a change to a shared library is pushed or a pull request is"
            + " opened: a break is not forbidden, but it needs a decision (change the callers in"
            + " the same change, keep the old member beside the new one, or bump the version)."
            + " A built jar links by name and descriptor, so a change every caller would still"
            + " compile with (String to CharSequence, int to long) is a binary break all the"
            + " same.");
    return result;
  }
}
