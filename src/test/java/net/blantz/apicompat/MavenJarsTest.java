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

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MavenJarsTest {

  @TempDir private Path dir;
  private HttpServer server;
  private String url;
  private final Map<String, byte[]> files = new ConcurrentHashMap<>();
  private final List<String> asked = new ArrayList<>();

  @BeforeEach
  void serve() throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          final String path = exchange.getRequestURI().getPath();
          final String auth = exchange.getRequestHeaders().getFirst("Authorization");
          synchronized (asked) {
            asked.add(path + (auth == null ? "" : " [" + auth + "]"));
          }
          final byte[] body = files.get(path);
          if (body == null) {
            exchange.sendResponseHeaders(404, -1);
          } else {
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
          }
          exchange.close();
        });
    server.start();
    url = "http://127.0.0.1:" + server.getAddress().getPort();
  }

  @AfterEach
  void stop() {
    server.stop(0);
  }

  private MavenJars jars(final String privateUrl, final String tokenFile, final String... repos) {
    return new MavenJars(
        new Settings(
            "", List.of(), dir.toString(), "", 1, privateUrl, "me", tokenFile, List.of(repos)),
        HttpClient.newHttpClient());
  }

  @Test
  void aReleaseIsFetchedOnceFromTheFirstRepositoryThatHasIt() throws IOException {
    files.put("/second/net/x/lib/1.2/lib-1.2.jar", "jar".getBytes(StandardCharsets.UTF_8));
    final MavenJars jars = jars("", "", url + "/first/", " ", url + "/second");
    final Path jar = jars.fetch("net.x:lib:1.2");
    assertThat(jar).isEqualTo(dir.resolve("jars/net.x/lib/1.2/lib-1.2.jar"));
    assertThat(jar).hasContent("jar");
    assertThat(asked)
        .containsExactly("/first/net/x/lib/1.2/lib-1.2.jar", "/second/net/x/lib/1.2/lib-1.2.jar");
    files.clear();
    assertThat(jars.fetch("net.x:lib:1.2")).isEqualTo(jar);
    assertThat(asked).hasSize(2);
  }

  @Test
  void thePrivateRepositoryIsAskedFirstAndAloneGetsTheCredentials() throws IOException {
    final Path token = dir.resolve("token");
    Files.writeString(token, " s3cret\n");
    files.put("/pub/g/a/1/a-1.jar", new byte[] {1});
    final String basic =
        "Basic " + Base64.getEncoder().encodeToString("me:s3cret".getBytes(StandardCharsets.UTF_8));
    assertThat(jars(url + "/priv", token.toString(), url + "/pub").fetch("g:a:1")).exists();
    assertThat(asked).containsExactly("/priv/g/a/1/a-1.jar [" + basic + "]", "/pub/g/a/1/a-1.jar");
    asked.clear();
    files.put("/priv/g/a/2/a-2.jar", new byte[] {2});
    assertThat(jars(url + "/priv", token.toString(), url + "/pub").fetch("g:a:2")).exists();
    assertThat(asked).containsExactly("/priv/g/a/2/a-2.jar [" + basic + "]");
  }

  @Test
  void aSnapshotIsFetchedEveryTimeByItsNewestTimestamp() throws IOException {
    final String folder = "/r/g/a/1.0-SNAPSHOT/";
    files.put(
        folder + "maven-metadata.xml",
        ("<metadata><versioning><snapshot><timestamp>20261223.101500</timestamp>\n"
                + "  <buildNumber>7</buildNumber></snapshot></versioning></metadata>")
            .getBytes(StandardCharsets.UTF_8));
    files.put(folder + "a-1.0-20261223.101500-7.jar", "one".getBytes(StandardCharsets.UTF_8));
    final MavenJars jars = jars("", "", url + "/r");
    final Path jar = jars.fetch("g:a:1.0-SNAPSHOT");
    assertThat(jar)
        .isEqualTo(dir.resolve("jars/g/a/1.0-SNAPSHOT/a-1.0-SNAPSHOT.jar"))
        .hasContent("one");
    files.put(folder + "a-1.0-20261223.101500-7.jar", "two".getBytes(StandardCharsets.UTF_8));
    assertThat(jars.fetch("g:a:1.0-SNAPSHOT")).hasContent("two");
    assertThat(asked)
        .containsExactly(
            folder + "maven-metadata.xml",
            folder + "a-1.0-20261223.101500-7.jar",
            folder + "maven-metadata.xml",
            folder + "a-1.0-20261223.101500-7.jar");
  }

  @Test
  void aSnapshotWithoutUsableMetadataIsAskedForByItsPlainName() {
    final String folder = "/r/g/a/1.0-SNAPSHOT/";
    files.put(folder + "a-1.0-SNAPSHOT.jar", "plain".getBytes(StandardCharsets.UTF_8));
    assertThat(jars("", "", url + "/r").fetch("g:a:1.0-SNAPSHOT")).hasContent("plain");
    files.put(folder + "maven-metadata.xml", "<metadata/>".getBytes(StandardCharsets.UTF_8));
    assertThat(jars("", "", url + "/r").fetch("g:a:1.0-SNAPSHOT")).hasContent("plain");
  }

  @Test
  void aVersionNoRepositoryHasSaysWhatEachAnswered() {
    assertThatThrownBy(
            () -> jars("", "", url + "/a", "http://127.0.0.1:1/b", "not a url").fetch("g:a:9"))
        .isInstanceOf(ApiCompatException.class)
        .hasMessageStartingWith("No jar for g:a:9 (" + url + "/a: 404; http://127.0.0.1:1/b: ")
        .hasMessageContaining("; not a url: ");
    assertThatThrownBy(() -> jars("", "").fetch("g:a:9")).hasMessage("No jar for g:a:9 ()");
  }

  @Test
  void coordinatesThatAreNotThreePlainPartsAreRefused() {
    for (final String bad : new String[] {"g:a", "g:a:1:x", "g/../x:a:1", "g:a:..", "g:a:1 ", ""}) {
      assertThatThrownBy(() -> jars("", "", url).fetch(bad))
          .isInstanceOf(ApiCompatException.class)
          .hasMessage("Not group:artifact:version: " + bad);
    }
    assertThat(asked).isEmpty();
  }

  @Test
  void aTokenFileThatCannotBeReadIsNamedAndAnInterruptStopsTheFetch() {
    final Path missing = dir.resolve("nope");
    assertThatThrownBy(() -> jars(url + "/priv", missing.toString()).fetch("g:a:1"))
        .isInstanceOf(ApiCompatException.class)
        .hasMessage("The token file " + missing + " could not be read");
    Thread.currentThread().interrupt();
    assertThatThrownBy(() -> jars("", "", url + "/r").fetch("g:a:1"))
        .isInstanceOf(ApiCompatException.class)
        .hasMessage("Interrupted while fetching from " + url + "/r");
    assertThat(Thread.interrupted()).isTrue();
  }
}
