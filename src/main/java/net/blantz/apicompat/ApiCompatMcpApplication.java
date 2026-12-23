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

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Starts the API compatibility MCP server: stdio by default, Streamable HTTP with the {@code http}
 * profile.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public final class ApiCompatMcpApplication {

  private ApiCompatMcpApplication() {}

  /**
   * Runs the server.
   *
   * @param args Spring Boot arguments, such as {@code --spring.profiles.active=http}
   */
  public static void main(final String[] args) {
    SpringApplication.run(ApiCompatMcpApplication.class, args);
  }
}
