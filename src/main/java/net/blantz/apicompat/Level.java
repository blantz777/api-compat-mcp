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

/** What a difference does to an application built against the earlier version. */
enum Level {
  /** It fails at run time until rebuilt, or cannot be rebuilt without edits. */
  BINARY("binary break"),
  /** Its built jar keeps working, but it no longer compiles as written. */
  SOURCE("source break"),
  /** It compiles and links, and may act differently. */
  BEHAVIOUR("behaviour risk"),
  /** Nothing: an addition. */
  SAFE("safe");

  private final String label;

  Level(final String label) {
    this.label = label;
  }

  /**
   * The name used in a report.
   *
   * @return the label
   */
  String label() {
    return label;
  }

  /**
   * Whether a dependent must be changed or rebuilt because of it.
   *
   * @return {@code true} for a binary or source break
   */
  boolean breaks() {
    return this == BINARY || this == SOURCE;
  }
}
