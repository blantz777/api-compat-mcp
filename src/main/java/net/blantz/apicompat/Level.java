/*
 * Copyright 2026 Brian Lantz
 * SPDX-License-Identifier: Apache-2.0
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
