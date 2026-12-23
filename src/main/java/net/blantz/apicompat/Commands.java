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
