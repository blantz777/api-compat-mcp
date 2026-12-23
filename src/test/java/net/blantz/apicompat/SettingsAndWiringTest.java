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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.FilterChain;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.blantz.mcp.api.ToolDefinition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class SettingsAndWiringTest {

  private static Settings settings(
      final String scratch, final String composite, final String file) {
    return new Settings("", List.of(), scratch, composite, 1, "", "", file, List.of());
  }

  @Test
  void foldersComeFromTheSettingsOrTheirDefaults(@TempDir final Path dir) {
    final String home = System.getProperty("user.home");
    assertThat(settings(" ", "", "").scratchDir())
        .isEqualTo(Path.of(home, ".cache/api-compat-mcp"));
    assertThat(settings(dir.toString(), "", "").scratchDir()).isEqualTo(dir);
    assertThat(settings("", " ", "").compositeDir()).isNull();
    assertThat(settings("", "~/cb", "").compositeDir()).isEqualTo(Path.of(home, "cb"));
    assertThat(settings("", "", "").workspaceDir()).isNull();
    assertThat(Fixtures.settings(dir, dir).workspaceDir()).isEqualTo(dir);
  }

  @Test
  void theMavenSecretIsReadFromItsFileWhenNeeded(@TempDir final Path dir) throws Exception {
    final Path file = dir.resolve("token");
    Files.writeString(file, " first \n");
    final Settings settings = settings("", "", " " + file + " ");
    assertThat(settings.mavenSecret()).isEqualTo("first");
    Files.writeString(file, "second");
    assertThat(settings.mavenSecret()).isEqualTo("second");
    assertThat(settings("", "", " ").mavenSecret()).isEmpty();
    final Path missing = dir.resolve("nope");
    assertThatThrownBy(() -> settings("", "", missing.toString()).mavenSecret())
        .isInstanceOf(ApiCompatException.class)
        .hasMessage("The token file " + missing + " could not be read")
        .hasCauseInstanceOf(java.io.IOException.class);
  }

  @Test
  void theToolsAreWiredToTheSettingsAndServedByTheCatalog(@TempDir final Path dir)
      throws Exception {
    final Path workspace = Files.createDirectories(dir.toRealPath().resolve("ws"));
    final Path app = Files.createDirectories(workspace.resolve("app"));
    Files.writeString(app.resolve("A.java"), "class A { Widget w; }");
    final Wiring wiring = new Wiring();
    final Catalog catalog =
        new Catalog(wiring.compatTools(Fixtures.settings(workspace, dir.resolve("scratch"))));
    assertThat(catalog.toolDefinitions())
        .extracting(ToolDefinition::name)
        .containsExactly("api_compare", "api_callers");
    assertThat(
            catalog
                .toolDefinitions()
                .get(1)
                .executeTool(Fixtures.json("type", "Widget", "dependents", "app"), null)
                .get(0)
                .path("text")
                .asText())
        .isEqualTo("1 uses of Widget in app:\napp/A.java:1: class A { Widget w; }");
    assertThat(wiring.stdioMcpServer(catalog)).isNotNull();
  }

  @Test
  void theCatalogIntroducesTheServer() {
    final Settings settings = settings("", "", "");
    final Catalog catalog = new Catalog(new Wiring().compatTools(settings));
    assertThat(catalog.mcpServerName()).isEqualTo("api-compat-mcp");
    assertThat(catalog.mcpServerVersion()).isEqualTo("dev");
    assertThat(Catalog.version("1.2.3")).isEqualTo("1.2.3");
    final ObjectNode request = JsonNodeFactory.instance.objectNode();
    request.putObject("params").put("protocolVersion", "2025-06-18");
    final ObjectNode result = catalog.buildInitializeResult(request);
    assertThat(result.path("serverInfo").path("name").asText()).isEqualTo("api-compat-mcp");
    assertThat(result.path("instructions").asText())
        .startsWith("Checks a Java library change against the applications already built on it.")
        .contains("api_compare", "binary break");
  }

  @Test
  void httpDoesNotStartWithoutAKey() {
    assertThatThrownBy(() -> new Wiring().mcpApiKeyFilter(" ", "X-API-Key"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("The http profile needs a key: set MCP_API_KEY, and send it as X-API-Key");
    final FilterRegistrationBean<ApiKeyFilter> registration =
        new Wiring().mcpApiKeyFilter("k", "X-Key");
    assertThat(registration.getFilter()).isNotNull();
    assertThat(registration.getUrlPatterns()).containsExactly("/mcp");
  }

  @Test
  void onlyARequestWithTheKeyGetsThrough() throws Exception {
    final ApiKeyFilter filter = new ApiKeyFilter("k3y", "X-Key");
    final FilterChain chain = mock(FilterChain.class);

    final MockHttpServletRequest good = new MockHttpServletRequest("POST", "/mcp");
    good.addHeader("X-Key", "k3y");
    final MockHttpServletResponse passed = new MockHttpServletResponse();
    filter.doFilter(good, passed, chain);
    verify(chain).doFilter(good, passed);
    assertThat(passed.getStatus()).isEqualTo(200);

    for (final String wrong : new String[] {"nope", null}) {
      final MockHttpServletRequest bad = new MockHttpServletRequest("POST", "/mcp");
      if (wrong != null) {
        bad.addHeader("X-Key", wrong);
      }
      final MockHttpServletResponse refused = new MockHttpServletResponse();
      filter.doFilter(bad, refused, chain);
      verify(chain, never()).doFilter(bad, refused);
      assertThat(refused.getStatus()).isEqualTo(401);
      assertThat(refused.getContentType()).isEqualTo("application/json");
      assertThat(refused.getContentAsString())
          .isEqualTo("{\"error\":\"unauthorized: missing or invalid X-Key header\"}");
    }
  }

  @Test
  void argumentsAreReadLeniently() {
    final ObjectNode raw = JsonNodeFactory.instance.objectNode();
    raw.put("text", "  padded ").put("blank", "  ").put("count", 7).put("words", "12");
    raw.put("bad", "seven").put("yes", true).put("yesText", "true").putNull("nothing");
    final CallArgs args = new CallArgs(raw);
    assertThat(args.has("text")).isTrue();
    assertThat(args.has("blank")).isFalse();
    assertThat(args.has("nothing")).isFalse();
    assertThat(args.has("absent")).isFalse();
    assertThat(args.has("count")).isTrue();
    assertThat(args.text("text")).isEqualTo("padded");
    assertThat(args.text("absent")).isEmpty();
    assertThat(args.text("count")).isEqualTo("7");
    assertThat(args.need("text")).isEqualTo("padded");
    assertThatThrownBy(() -> args.need("blank"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Missing argument: blank");
    assertThat(args.node("count").asInt()).isEqualTo(7);
    assertThat(args.node("absent").isMissingNode()).isTrue();
    assertThat(args.number("count", 1)).isEqualTo(7);
    assertThat(args.number("words", 1)).isEqualTo(12);
    assertThat(args.number("absent", 3)).isEqualTo(3);
    assertThatThrownBy(() -> args.number("bad", 1))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("bad must be a whole number, not seven");
    assertThat(args.flag("yes")).isTrue();
    assertThat(args.flag("yesText")).isTrue();
    assertThat(args.flag("absent")).isFalse();
  }

  @Test
  void aFindingAndALevelNameThemselvesForAReport() {
    assertThat(Finding.simple("a.b.Outer$Inner")).isEqualTo("Outer.Inner");
    assertThat(Finding.simple("NoPackage")).isEqualTo("NoPackage");
    assertThat(new Finding(Level.SAFE, "a.B", null, "t", false).where()).isEqualTo("B");
    assertThat(new Finding(Level.SAFE, "a.B$C", "m", "t", false).where()).isEqualTo("B.C.m");
    assertThat(Level.values())
        .extracting(Level::label)
        .containsExactly("binary break", "source break", "behaviour risk", "safe");
    assertThat(Level.values()).extracting(Level::breaks).containsExactly(true, true, false, false);
    assertThat(new ApiCompatException("m").getMessage()).isEqualTo("m");
  }
}
