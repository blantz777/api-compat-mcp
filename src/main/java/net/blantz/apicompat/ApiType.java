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

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One public or protected class, interface, enum or annotation of a library.
 *
 * @param name its full name, a nested type's with {@code $}
 * @param kind class, interface, enum or annotation
 * @param mods its modifiers: public, protected, static, final, abstract
 * @param supers its superclass (unless {@code Object}) and the interfaces it names
 * @param members its public and protected members by {@link ApiMember#key()}, sorted
 */
record ApiType(
    String name,
    String kind,
    Set<String> mods,
    List<String> supers,
    Map<String, ApiMember> members) {

  /**
   * Whether the type carries a modifier.
   *
   * @param mod the modifier, such as {@code final}
   * @return {@code true} when it does
   */
  boolean is(final String mod) {
    return mods.contains(mod);
  }

  /**
   * Whether any member has this name, whatever its descriptor.
   *
   * @param member the member's name
   * @return {@code true} when one does
   */
  boolean hasNamed(final String member) {
    return members.values().stream().anyMatch(m -> m.name().equals(member));
  }
}
