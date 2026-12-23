/*
 * Copyright 2026 Brian Lantz
 * SPDX-License-Identifier: Apache-2.0
 */
package net.blantz.apicompat;

import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * One public or protected field, method or constructor, as a caller's class file links to it.
 *
 * @param name the member's name; {@code <init>} for a constructor
 * @param descriptor its JVM descriptor, which together with the name is what linking goes by
 * @param declaration how it reads in source, with full type names
 * @param mods its modifiers: public, protected, static, final, abstract, default
 * @param method {@code true} for a method or constructor, {@code false} for a field
 * @param thrown the exceptions it declares, sorted
 * @param constant a constant field's value as source would write it, else {@code null}
 * @param code a fingerprint of a method's instructions, {@code null} when it has none
 * @param generics its generic signature, {@code null} when it uses no generics
 */
record ApiMember(
    String name,
    String descriptor,
    String declaration,
    Set<String> mods,
    boolean method,
    List<String> thrown,
    @Nullable String constant,
    @Nullable String code,
    @Nullable String generics) {

  /**
   * The key two versions of a member share when a built caller still finds it.
   *
   * @return the name and the descriptor
   */
  String key() {
    return name + " " + descriptor;
  }

  /**
   * Whether the member carries a modifier.
   *
   * @param mod the modifier, such as {@code static}
   * @return {@code true} when it does
   */
  boolean is(final String mod) {
    return mods.contains(mod);
  }
}
