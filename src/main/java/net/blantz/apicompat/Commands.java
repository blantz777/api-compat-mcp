/*
 * Copyright 2026 Brian Lantz
 * SPDX-License-Identifier: Apache-2.0
 */
package net.blantz.apicompat;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/** Runs a program and waits for it: git, and a repository's own build. */
@FunctionalInterface
interface Commands {

  /**
   * What a program left behind.
   *
   * @param exit its exit code; negative when it could not be started or was stopped
   * @param output what it wrote, standard output and error together
   */
  record Result(int exit, String output) {

    /**
     * Whether the program succeeded.
     *
     * @return {@code true} for exit code 0
     */
    boolean ok() {
      return exit == 0;
    }

    /**
     * The end of the output, where a build says what failed.
     *
     * @param most the most characters to keep
     * @return the last characters
     */
    String tail(final int most) {
      return output.substring(Math.max(0, output.length() - most)).strip();
    }
  }

  /**
   * Runs a program.
   *
   * @param folder the folder to run it in
   * @param limit how long it may take
   * @param command the program and its arguments
   * @return its exit code and output
   */
  Result run(Path folder, Duration limit, List<String> command);
}
