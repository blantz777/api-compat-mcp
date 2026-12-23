/*
 * Copyright 2026 Brian Lantz
 * SPDX-License-Identifier: Apache-2.0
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
