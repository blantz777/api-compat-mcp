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

import java.net.http.HttpClient;
import java.time.Duration;
import net.blantz.mcpserver.config.McpToolProvider;
import net.blantz.mcpserver.service.StdioMcpServer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** The beans: the tools, and the transport the active profile asks for. */
@Configuration
public class Wiring {

  /** Creates the configuration. */
  public Wiring() {}

  /**
   * The tools, with real git, real builds and real Maven repositories behind them.
   *
   * @param settings where the repositories are and what may be read
   * @return the tools
   */
  @Bean
  CompatTools compatTools(final Settings settings) {
    final Places places = new Places(settings);
    final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
    return new CompatTools(
        places, new Sources(settings, places, new Processes(), new MavenJars(settings, http)));
  }

  /**
   * The stdio transport: JSON-RPC on stdin and stdout, for a client that starts the server itself.
   *
   * @param tools the tools to serve
   * @return the server, which runs until stdin closes
   */
  @Bean
  @Profile("stdio")
  public StdioMcpServer stdioMcpServer(final McpToolProvider tools) {
    return new StdioMcpServer(tools);
  }

  /**
   * Guards {@code /mcp} over HTTP with a key every request must carry.
   *
   * <p>Whoever reaches the endpoint can have a repository's build run, so the HTTP profile does not
   * start without a key.
   *
   * @param apiKey the key ({@code MCP_API_KEY})
   * @param headerName the header it travels in
   * @return the filter's registration
   */
  @Bean
  @Profile("http")
  public FilterRegistrationBean<ApiKeyFilter> mcpApiKeyFilter(
      @Value("${mcp.api-key:}") final String apiKey,
      @Value("${mcp.api-key-header:X-API-Key}") final String headerName) {
    if (apiKey.isBlank()) {
      throw new IllegalStateException(
          "The http profile needs a key: set MCP_API_KEY, and send it as " + headerName);
    }
    final FilterRegistrationBean<ApiKeyFilter> registration = new FilterRegistrationBean<>();
    registration.setFilter(new ApiKeyFilter(apiKey, headerName));
    registration.addUrlPatterns("/mcp");
    return registration;
  }
}
