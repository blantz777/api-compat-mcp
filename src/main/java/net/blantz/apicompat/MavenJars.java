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
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches a published version's jar from the Maven repositories in the settings.
 *
 * <p>Addresses come only from the settings, and the coordinates' three parts are checked before
 * they become part of one. The private repository's credentials go to that repository alone.
 */
final class MavenJars {

  /** What a published version looks like: {@code group:artifact:version}. */
  static final Pattern COORDINATES = Pattern.compile("([\\w.-]+):([\\w.-]+):([\\w.-]+)");

  private static final Pattern SNAPSHOT =
      Pattern.compile(
          "<timestamp>([\\w.]+)</timestamp>\\s*<buildNumber>(\\d+)</buildNumber>", Pattern.DOTALL);
  private static final String SNAPSHOT_END = "-SNAPSHOT";
  private static final int OK = 200;
  private static final Duration LIMIT = Duration.ofSeconds(60);

  private final Settings settings;
  private final HttpClient http;

  /**
   * Creates the fetcher.
   *
   * @param settings the repositories and where fetched jars are kept
   * @param http the client to fetch with
   */
  MavenJars(final Settings settings, final HttpClient http) {
    this.settings = settings;
    this.http = http;
  }

  /**
   * The jar of a published version. A release is fetched once and kept; a snapshot is fetched every
   * time, since it changes.
   *
   * @param coordinates {@code group:artifact:version}
   * @return the jar's file in the scratch folder
   * @throws ApiCompatException when no repository has it
   */
  Path fetch(final String coordinates) {
    final Matcher parts = COORDINATES.matcher(coordinates);
    if (!parts.matches() || coordinates.contains("..")) {
      throw new ApiCompatException("Not group:artifact:version: " + coordinates);
    }
    final String group = parts.group(1);
    final String artifact = parts.group(2);
    final String version = parts.group(3);
    final boolean snapshot = version.endsWith(SNAPSHOT_END);
    final Path folderOnDisk =
        settings.scratchDir().resolve("jars").resolve(group).resolve(artifact).resolve(version);
    final Path jar = folderOnDisk.resolve(artifact + "-" + version + ".jar");
    if (snapshot || !Files.isRegularFile(jar)) {
      final String folder = group.replace('.', '/') + "/" + artifact + "/" + version + "/";
      final List<String> tried = new ArrayList<>();
      boolean found = false;
      if (!settings.mavenPrivateUrl().isBlank()) {
        final String basic =
            Base64.getEncoder()
                .encodeToString(
                    (settings.mavenUser() + ":" + settings.mavenSecret())
                        .getBytes(StandardCharsets.UTF_8));
        found = from(settings.mavenPrivateUrl(), "Basic " + basic, folder, parts, jar, tried);
      }
      for (final String repo : settings.mavenRepos()) {
        if (!found && !repo.isBlank()) {
          found = from(repo, "", folder, parts, jar, tried);
        }
      }
      if (!found) {
        throw new ApiCompatException(
            "No jar for " + coordinates + " (" + String.join("; ", tried) + ")");
      }
    }
    return jar;
  }

  private boolean from(
      final String repo,
      final String authorization,
      final String folder,
      final Matcher parts,
      final Path jar,
      final List<String> tried) {
    final String base = repo.strip().replaceFirst("/+$", "") + "/" + folder;
    final String artifact = parts.group(2);
    final String version = parts.group(3);
    boolean found = false;
    try {
      String file = artifact + "-" + version + ".jar";
      if (version.endsWith(SNAPSHOT_END)) {
        final HttpResponse<byte[]> metadata = get(base + "maven-metadata.xml", authorization);
        final Matcher stamp = SNAPSHOT.matcher(new String(metadata.body(), StandardCharsets.UTF_8));
        if (metadata.statusCode() == OK && stamp.find()) {
          file =
              artifact
                  + "-"
                  + version.substring(0, version.length() - SNAPSHOT_END.length())
                  + "-"
                  + stamp.group(1)
                  + "-"
                  + stamp.group(2)
                  + ".jar";
        }
      }
      final HttpResponse<byte[]> answer = get(base + file, authorization);
      if (answer.statusCode() == OK) {
        Files.createDirectories(jar.resolveSibling(".").normalize());
        Files.write(jar, answer.body());
        found = true;
      } else {
        tried.add(repo + ": " + answer.statusCode());
      }
    } catch (IOException | IllegalArgumentException e) {
      tried.add(repo + ": " + e.getMessage());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new ApiCompatException("Interrupted while fetching from " + repo, e);
    }
    return found;
  }

  private HttpResponse<byte[]> get(final String address, final String authorization)
      throws IOException, InterruptedException {
    final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(address)).timeout(LIMIT);
    if (!authorization.isEmpty()) {
      request.header("Authorization", authorization);
    }
    return http.send(request.GET().build(), HttpResponse.BodyHandlers.ofByteArray());
  }
}
