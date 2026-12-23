/*
 * Copyright 2026 Brian Lantz
 * SPDX-License-Identifier: Apache-2.0
 */
package net.blantz.apicompat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Runs programs as child processes, their output kept in a file so a long build cannot block. */
final class Processes implements Commands {

  /** Creates the runner. */
  Processes() {}

  @Override
  public Result run(final Path folder, final Duration limit, final List<String> command) {
    final Path log;
    try {
      log = Files.createTempFile("api-compat-", ".log");
    } catch (IOException e) {
      return new Result(-1, "Could not create a temporary file: " + e.getMessage());
    }
    Result result;
    try {
      final Process process =
          new ProcessBuilder(command)
              .directory(folder.toFile())
              .redirectErrorStream(true)
              .redirectOutput(log.toFile())
              .start();
      process.getOutputStream().close();
      if (process.waitFor(limit.toMillis(), TimeUnit.MILLISECONDS)) {
        result = new Result(process.exitValue(), read(log));
      } else {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
        result =
            new Result(
                -1,
                read(log) + "\nStopped after " + limit.toSeconds() + " s: " + command.getFirst());
      }
    } catch (IOException e) {
      result = new Result(-1, "Could not run " + command.getFirst() + ": " + e.getMessage());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      result = new Result(-1, "Interrupted while running " + command.getFirst());
    } finally {
      delete(log);
    }
    return result;
  }

  private static String read(final Path log) throws IOException {
    return new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
  }

  private static void delete(final Path log) {
    try {
      Files.deleteIfExists(log);
    } catch (IOException e) {
      // A leftover temporary file is no reason to fail the comparison.
      log.toFile().deleteOnExit();
    }
  }
}
