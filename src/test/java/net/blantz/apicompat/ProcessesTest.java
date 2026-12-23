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

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProcessesTest {

  private static final Duration LONG = Duration.ofSeconds(30);

  @TempDir private Path dir;
  private final Processes processes = new Processes();

  @Test
  void aProgramsExitCodeAndBothOutputsComeBack() {
    final Commands.Result fine =
        processes.run(dir, LONG, List.of("sh", "-c", "echo out; echo err >&2; pwd"));
    assertThat(fine.ok()).isTrue();
    assertThat(fine.exit()).isZero();
    assertThat(fine.output()).contains("out\n", "err\n", dir.getFileName().toString());
    final Commands.Result failed = processes.run(dir, LONG, List.of("sh", "-c", "echo no; exit 3"));
    assertThat(failed.ok()).isFalse();
    assertThat(failed.exit()).isEqualTo(3);
    assertThat(failed.output()).isEqualTo("no\n");
  }

  @Test
  void aProgramThatWaitsForInputGetsNone() {
    assertThat(processes.run(dir, LONG, List.of("sh", "-c", "cat; echo done")).output())
        .isEqualTo("done\n");
  }

  @Test
  void aProgramThatTakesTooLongIsStopped() {
    final long start = System.nanoTime();
    final Commands.Result slow =
        processes.run(dir, Duration.ofSeconds(1), List.of("sh", "-c", "echo begun; sleep 60"));
    assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(30));
    assertThat(slow.ok()).isFalse();
    assertThat(slow.exit()).isEqualTo(-1);
    assertThat(slow.output()).isEqualTo("begun\n\nStopped after 1 s: sh");
  }

  @Test
  void aProgramThatCannotBeStartedIsAnAnswerNotAFailure() {
    final Commands.Result missing = processes.run(dir, LONG, List.of("no-such-program-here", "x"));
    assertThat(missing.exit()).isEqualTo(-1);
    assertThat(missing.output()).startsWith("Could not run no-such-program-here: ");
  }

  @Test
  void anInterruptStopsTheWaitAndStaysSet() {
    Thread.currentThread().interrupt();
    final Commands.Result result = processes.run(dir, LONG, List.of("sh", "-c", "sleep 5"));
    assertThat(Thread.interrupted()).isTrue();
    assertThat(result.exit()).isEqualTo(-1);
    assertThat(result.output()).isEqualTo("Interrupted while running sh");
  }

  @Test
  void theTailIsTheEndOfTheOutput() {
    final Commands.Result result = new Commands.Result(1, "first line\nlast line\n");
    assertThat(result.tail(9)).isEqualTo("ast line");
    assertThat(result.tail(1000)).isEqualTo("first line\nlast line");
  }
}
