/*
 * Copyright 2026 Brian Lantz
 * SPDX-License-Identifier: Apache-2.0
 */
package net.blantz.apicompat;

import org.jspecify.annotations.Nullable;

/**
 * One difference between two versions of a library's API.
 *
 * @param level what it does to a dependent
 * @param type the full name of the type it is in
 * @param member the member's name, {@code null} when the difference is the type's own
 * @param text the difference in words
 * @param constant {@code true} when it is a constant's changed value
 */
record Finding(Level level, String type, @Nullable String member, String text, boolean constant) {

  /**
   * The type's name as source writes it, without its package.
   *
   * @param type a full name, a nested type's with {@code $}
   * @return the simple name, a nested type's with a dot
   */
  static String simple(final String type) {
    return type.substring(type.lastIndexOf('.') + 1).replace('$', '.');
  }

  /**
   * Where the difference is, for a report.
   *
   * @return the type's simple name, and the member's after a dot
   */
  String where() {
    return simple(type) + (member == null ? "" : "." + member);
  }
}
