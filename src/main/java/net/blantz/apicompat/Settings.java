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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * What the server is told at start: where the repositories are, what it may read, and where
 * published versions come from.
 *
 * <p>Every value can come from the environment ({@code APICOMPAT_WORKSPACE}, {@code
 * APICOMPAT_ROOTS}, ...) or the command line ({@code --apicompat.workspace=...}).
 *
 * @param workspace a folder of repositories, so one can be named by its folder name
 * @param roots further folders a path argument may point into
 * @param scratch where earlier commits are built and fetched jars are kept
 * @param composite a Gradle composite build in which the workspace's live checkouts are compiled
 * @param buildTimeoutSeconds the longest one build may take
 * @param mavenPrivateUrl a Maven repository that needs credentials, asked first
 * @param mavenUser the user for it
 * @param mavenTokenFile a file holding the password or token for it
 * @param mavenRepos the Maven repositories asked without credentials
 */
@ConfigurationProperties("apicompat")
public record Settings(
    @DefaultValue("") String workspace,
    @DefaultValue List<String> roots,
    @DefaultValue("") String scratch,
    @DefaultValue("") String composite,
    @DefaultValue("600") long buildTimeoutSeconds,
    @DefaultValue("") String mavenPrivateUrl,
    @DefaultValue("") String mavenUser,
    @DefaultValue("") String mavenTokenFile,
    @DefaultValue("https://repo.maven.apache.org/maven2") List<String> mavenRepos) {

  /**
   * A path as the user wrote it, with a leading {@code ~} as their home folder.
   *
   * @param text the path
   * @return the path, absolute when the text was or began with {@code ~}
   */
  static Path path(final String text) {
    final String stripped = text.strip();
    final String home = System.getProperty("user.home");
    return Path.of(
        "~".equals(stripped) || stripped.startsWith("~/")
            ? home + stripped.substring(1)
            : stripped);
  }

  /**
   * The scratch folder.
   *
   * @return the folder set, or {@code ~/.cache/api-compat-mcp}
   */
  public Path scratchDir() {
    return scratch.isBlank() ? path("~/.cache/api-compat-mcp") : path(scratch);
  }

  /**
   * The workspace.
   *
   * @return the folder, or {@code null} when none was set
   */
  public @Nullable Path workspaceDir() {
    return workspace.isBlank() ? null : path(workspace);
  }

  /**
   * The composite build.
   *
   * @return its folder, or {@code null} when none was set
   */
  public @Nullable Path compositeDir() {
    return composite.isBlank() ? null : path(composite);
  }

  /**
   * The private Maven repository's password or token, read when needed.
   *
   * @return the secret; the empty string when no file was named
   * @throws ApiCompatException when the file cannot be read
   */
  public String mavenSecret() {
    String secret = "";
    if (!mavenTokenFile.isBlank()) {
      try {
        secret = Files.readString(path(mavenTokenFile), StandardCharsets.UTF_8).strip();
      } catch (IOException e) {
        // The path is named; the file's content never is.
        throw new ApiCompatException("The token file " + mavenTokenFile + " could not be read", e);
      }
    }
    return secret;
  }
}
