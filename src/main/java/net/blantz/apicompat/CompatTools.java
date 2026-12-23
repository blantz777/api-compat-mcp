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
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import net.blantz.mcp.api.ToolDefinition;
import net.blantz.mcp.api.ToolEffect;
import net.blantz.mcp.api.ToolErrors;
import net.blantz.mcp.api.ToolParameter;

/** The tools: compare two versions of a library, and find who uses a type or a member. */
final class CompatTools {

  private static final String LIBRARY = "library";
  private static final String DEPENDENTS = "dependents";
  private static final String REPO_HELP =
      "a repository's folder name in the workspace, or its absolute path";

  private final Places places;
  private final Sources sources;
  private final Lock oneAtATime = new ReentrantLock();

  /**
   * Creates the tools.
   *
   * @param places what a caller's names and paths may point at
   * @param sources finds each side's classes
   */
  CompatTools(final Places places, final Sources sources) {
    this.places = places;
    this.sources = sources;
  }

  /**
   * The tools for an MCP client.
   *
   * @return {@code api_compare} and {@code api_callers}
   */
  List<ToolDefinition> all() {
    return List.of(
        new ToolDefinition(
            "api_compare",
            "Compare a Java library's public API with an earlier version and say what breaks."
                + " Every difference is sorted into binary break (an application built against"
                + " the earlier version fails at run time until rebuilt), source break (it no"
                + " longer compiles as written), behaviour risk (a constant's value, changed"
                + " code) or safe, and each break lists the lines in the dependent repositories"
                + " that use it. The last line is the verdict: SAME, COMPATIBLE, BREAKS_UNUSED or"
                + " BREAKS_REACH_DEPENDENTS. Unless both sides are given as jars, folders or"
                + " published versions, this runs the library's own Gradle or Maven build, so it"
                + " can take minutes.",
            List.of(
                new ToolParameter(
                    LIBRARY,
                    "The library: "
                        + REPO_HELP
                        + ". Needed unless base and current are both jars, folders of classes or"
                        + " published versions.",
                    true),
                new ToolParameter(
                    "base",
                    "The earlier version: a commit (branch, tag or hash; built in a scratch"
                        + " clone), a published version as group:artifact:version, or the"
                        + " absolute path of a jar or folder of classes. Default "
                        + Sources.DEFAULT_BASE
                        + ".",
                    true),
                new ToolParameter(
                    "current",
                    "The later version: the absolute path of a jar or folder of classes, or"
                        + " group:artifact:version. Default: the library's checkout as it is,"
                        + " uncommitted work included, compiled by its own build.",
                    true),
                new ToolParameter(
                    DEPENDENTS,
                    "The repositories to search for uses of what breaks, separated by commas: "
                        + REPO_HELP
                        + ". Default: the library's dependents as the workspace lists them, if"
                        + " it does.",
                    true)),
            prompt -> false,
            (arguments, session) -> answer(this::compare, arguments),
            "api-compat",
            ToolEffect.WRITES),
        new ToolDefinition(
            "api_callers",
            "List the lines in repositories' Java sources that use a type, or one member of it:"
                + " the call sites a change to it would hit. A text search, so check what it"
                + " lists: a same-named method of another type can appear, and a use through"
                + " reflection cannot.",
            List.of(
                new ToolParameter(
                    "type", "The type's name, full or simple (a nested type as Outer.Inner)."),
                new ToolParameter(
                    "member",
                    "A method's or field's name, or <init> for constructors. Default: any use of"
                        + " the type.",
                    true),
                new ToolParameter(
                    DEPENDENTS,
                    "The repositories to search, separated by commas: "
                        + REPO_HELP
                        + ". Default: the dependents of the library named.",
                    true),
                new ToolParameter(
                    LIBRARY,
                    "The library the type is in, to search its dependents as the workspace lists"
                        + " them: "
                        + REPO_HELP
                        + ".",
                    true)),
            prompt -> false,
            (arguments, session) -> answer(this::callers, arguments),
            "api-compat",
            ToolEffect.READS));
  }

  /**
   * Runs a tool for an MCP client: a comparison that cannot be made is an answer the model can read
   * and act on, marked as an error, not a failure of the server.
   */
  private static ArrayNode answer(final Function<CallArgs, String> tool, final JsonNode arguments) {
    ArrayNode answer;
    try {
      answer =
          JsonNodeFactory.instance
              .arrayNode()
              .add(
                  JsonNodeFactory.instance
                      .objectNode()
                      .put("type", "text")
                      .put("text", tool.apply(new CallArgs(arguments))));
    } catch (ApiCompatException | IllegalArgumentException e) {
      answer = ToolErrors.errorContent(String.valueOf(e.getMessage()));
    }
    return answer;
  }

  /**
   * Compares two versions. One comparison at a time: two builds in the same scratch clone would
   * read each other's half-written classes.
   *
   * @param args library, base, current, dependents
   * @return the report
   */
  String compare(final CallArgs args) {
    oneAtATime.lock();
    try {
      return compared(args);
    } finally {
      oneAtATime.unlock();
    }
  }

  private String compared(final CallArgs args) {
    final Path library = args.has(LIBRARY) ? places.repo(args.text(LIBRARY)) : null;
    final Sources.Side base = sources.base(library, args.text("base"));
    final Sources.Side current = sources.current(library, args.text("current"));
    final Map<String, ApiType> before = types(base);
    final Map<String, ApiType> after = types(current);
    return Report.write(
        base.label() + " against " + current.label(),
        ApiDiff.diff(before, after),
        places.dependents(args.text(DEPENDENTS), library));
  }

  private static Map<String, ApiType> types(final Sources.Side side) {
    final Map<String, ApiType> types = ApiReader.read(side.classes());
    if (types.isEmpty()) {
      throw new ApiCompatException("No public classes in " + side.label());
    }
    return types;
  }

  /**
   * Finds the uses of a type or a member.
   *
   * @param args type, member, dependents, library
   * @return the uses, one per line, after a line that counts them
   */
  String callers(final CallArgs args) {
    final String type = args.need("type");
    final Path library = args.has(LIBRARY) ? places.repo(args.text(LIBRARY)) : null;
    final List<Path> repos = places.dependents(args.text(DEPENDENTS), library);
    if (repos.isEmpty()) {
      throw new ApiCompatException(
          "Nothing to search: name the dependents, or a library whose dependents the workspace"
              + " lists");
    }
    final List<String> uses =
        CallSites.find(repos, type, args.has("member") ? args.text("member") : null);
    final String what = type + (args.has("member") ? "." + args.text("member") : "");
    final String where =
        String.join(", ", repos.stream().map(repo -> repo.getFileName().toString()).toList());
    return uses.isEmpty()
        ? "No use of " + what + " found in " + where
        : uses.size() + " uses of " + what + " in " + where + ":\n" + String.join("\n", uses);
  }
}
