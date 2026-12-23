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

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

/**
 * Starts the real application over HTTP: the settings bind, the tools are served, the key holds.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "apicompat.workspace=/tmp/ws",
      "apicompat.roots=/tmp/a, /tmp/b",
      "apicompat.build-timeout-seconds=42",
      "apicompat.maven-repos=https://one.example/m2,https://two.example/m2",
      "mcp.api-key=test-key"
    })
@ActiveProfiles("http")
class ApiCompatMcpApplicationTest {

  @LocalServerPort private int port;
  @Autowired private Catalog catalog;
  @Autowired private Settings settings;

  private HttpResponse<String> post(final String key, final String method, final String params)
      throws Exception {
    final HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/mcp"))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .POST(
                HttpRequest.BodyPublishers.ofString(
                    "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\""
                        + method
                        + "\",\"params\":"
                        + params
                        + "}"));
    if (key != null) {
      request.header("X-API-Key", key);
    }
    return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  private static final String INITIALIZE =
      "{\"protocolVersion\":\"2025-06-18\",\"capabilities\":{},"
          + "\"clientInfo\":{\"name\":\"t\",\"version\":\"1\"}}";

  @Test
  void theSettingsBind() {
    assertThat(settings.workspace()).isEqualTo("/tmp/ws");
    assertThat(settings.roots()).containsExactly("/tmp/a", "/tmp/b");
    assertThat(settings.buildTimeoutSeconds()).isEqualTo(42);
    assertThat(settings.mavenRepos())
        .containsExactly("https://one.example/m2", "https://two.example/m2");
    assertThat(settings.scratch()).endsWith("/.cache/api-compat-mcp");
    assertThat(settings.mavenPrivateUrl()).isEmpty();
    assertThat(catalog.toolDefinitions()).hasSize(2);
  }

  @Test
  void mcpAnswersWithTheKeyAndRefusesWithoutIt() throws Exception {
    assertThat(post(null, "initialize", INITIALIZE).statusCode()).isEqualTo(401);
    final HttpResponse<String> answer = post("test-key", "initialize", INITIALIZE);
    assertThat(answer.statusCode()).isEqualTo(200);
    assertThat(answer.body()).contains("api-compat-mcp").contains("Run api_compare before");
  }
}
