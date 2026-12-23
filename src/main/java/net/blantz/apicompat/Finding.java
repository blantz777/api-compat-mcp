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
