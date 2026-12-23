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
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/** Writes a comparison as text a model or a person can read and act on. */
final class Report {

  /** The verdict when the two versions' APIs are the same. */
  static final String SAME = "Verdict: SAME (no difference in the public API)";

  private static final int MOST_USES = 12;
  private static final int MOST_SAFE = 600;

  private Report() {}

  /** Where the findings are, each place once, cut off when there are very many. */
  private static String places(final List<Finding> findings) {
    final String all =
        String.join(", ", new TreeSet<>(findings.stream().map(Finding::where).toList()));
    return all.length() > MOST_SAFE ? all.substring(0, MOST_SAFE) + " ..." : all;
  }

  /**
   * Writes the report.
   *
   * @param header what was compared with what
   * @param findings the differences
   * @param repos the repositories whose sources are searched for uses of what breaks
   * @return the report; its last line is the verdict
   */
  static String write(final String header, final List<Finding> findings, final List<Path> repos) {
    final List<String> lines = new ArrayList<>();
    final String names =
        String.join(", ", repos.stream().map(repo -> repo.getFileName().toString()).toList());
    lines.add(header + "; dependents searched: " + (names.isEmpty() ? "none" : names));
    int breaks = 0;
    int reaching = 0;
    for (final Level level : Level.values()) {
      final List<Finding> mine = findings.stream().filter(f -> f.level() == level).toList();
      if (mine.isEmpty()) {
        continue;
      }
      lines.add(level.label() + " (" + mine.size() + ")");
      if (level == Level.SAFE) {
        lines.add("  " + places(mine));
        continue;
      }
      // Changed code has no caller to name, since every caller gets it: one line for all of it.
      final List<Finding> rewritten =
          mine.stream().filter(f -> !level.breaks() && !f.constant()).toList();
      for (final Finding finding : mine) {
        if (rewritten.contains(finding)) {
          continue;
        }
        lines.add("  " + finding.where() + ": " + finding.text());
        if (level.breaks()) {
          breaks++;
        }
        final List<String> uses = CallSites.find(repos, finding.type(), finding.member());
        if (level.breaks() && !uses.isEmpty()) {
          reaching++;
        }
        uses.stream().limit(MOST_USES).forEach(use -> lines.add("      " + use));
        if (uses.size() > MOST_USES) {
          lines.add("      ... and " + (uses.size() - MOST_USES) + " more");
        }
        if (uses.isEmpty()) {
          lines.add("      no use found in " + (names.isEmpty() ? "any dependent" : names));
        }
      }
      if (!rewritten.isEmpty()) {
        lines.add("  code changed in: " + places(rewritten));
      }
    }
    if (findings.isEmpty()) {
      lines.add(SAME);
    } else if (reaching > 0) {
      lines.add("Verdict: BREAKS_REACH_DEPENDENTS (" + reaching + " of " + breaks + " breaks)");
    } else if (breaks > 0) {
      lines.add(
          "Verdict: BREAKS_UNUSED ("
              + breaks
              + " breaks, no use found"
              + (names.isEmpty() ? ": no dependents were searched" : "")
              + ")");
    } else {
      lines.add("Verdict: COMPATIBLE (no binary or source break)");
    }
    return String.join("\n", lines);
  }
}
