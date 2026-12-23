/*
 * Copyright 2026 Brian Lantz
 * SPDX-License-Identifier: Apache-2.0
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
