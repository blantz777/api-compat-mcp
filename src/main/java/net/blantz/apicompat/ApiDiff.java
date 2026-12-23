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

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;

/**
 * Compares two versions of a library's API and sorts every difference by what it does to an
 * application built against the earlier one.
 *
 * <p>A built jar links by name and descriptor, not by what would compile, so the rules here are the
 * JVM's: a parameter widened from {@code String} to {@code CharSequence} is a break although every
 * caller would still compile.
 */
final class ApiDiff {

  private static final String STATIC = "static";
  private static final String FINAL = "final";
  private static final String ABSTRACT = "abstract";
  private static final String PUBLIC = "public";

  private final Map<String, ApiType> current;
  private final List<Finding> findings = new ArrayList<>();

  private ApiDiff(final Map<String, ApiType> current) {
    this.current = current;
  }

  /**
   * Compares two versions.
   *
   * @param old the earlier version's types by name, sorted
   * @param current the later version's types by name, sorted
   * @return every difference, the earlier version's types first, in name order
   */
  static List<Finding> diff(final Map<String, ApiType> old, final Map<String, ApiType> current) {
    final ApiDiff diff = new ApiDiff(current);
    old.forEach((name, type) -> diff.type(type, current.get(name)));
    for (final String name : current.keySet()) {
      if (!old.containsKey(name)) {
        diff.add(Level.SAFE, name, null, "type added");
      }
    }
    return List.copyOf(diff.findings);
  }

  private void add(
      final Level level, final String type, final @Nullable String member, final String text) {
    findings.add(new Finding(level, type, member, text, false));
  }

  private void type(final ApiType a, final @Nullable ApiType b) {
    final String name = a.name();
    if (b == null) {
      add(Level.BINARY, name, null, "type removed, or no longer public");
    } else {
      header(a, b);
      a.members().forEach((key, member) -> member(a, b, member, b.members().get(key)));
      b.members()
          .forEach(
              (key, member) -> {
                if (!a.members().containsKey(key)) {
                  added(a, b, member);
                }
              });
    }
  }

  private void header(final ApiType a, final ApiType b) {
    final String name = a.name();
    if (!a.kind().equals(b.kind())) {
      add(Level.BINARY, name, null, "was a " + a.kind() + ", now a " + b.kind());
    }
    if (b.is(FINAL) && !a.is(FINAL)) {
      add(Level.BINARY, name, null, "now final: subclasses no longer load");
    }
    if (b.is(ABSTRACT) && !a.is(ABSTRACT) && "class".equals(a.kind())) {
      add(Level.BINARY, name, null, "now abstract: `new` fails with InstantiationError");
    }
    if (a.is(PUBLIC) && !b.is(PUBLIC)) {
      add(Level.BINARY, name, null, "no longer public");
    }
    final Set<String> gone = new TreeSet<>(a.supers());
    gone.removeAll(ancestors(b));
    for (final String parent : gone) {
      add(
          Level.BINARY,
          name,
          null,
          "no longer extends or implements " + parent + ": casts and calls through it fail");
    }
  }

  /** Everything a type extends or implements, as far as this library's own types tell. */
  private Set<String> ancestors(final ApiType type) {
    final Set<String> seen = new HashSet<>();
    final List<String> queue = new ArrayList<>(type.supers());
    while (!queue.isEmpty()) {
      final String next = queue.removeLast();
      if (seen.add(next) && current.containsKey(next)) {
        queue.addAll(current.get(next).supers());
      }
    }
    return seen;
  }

  private void member(
      final ApiType a, final ApiType b, final ApiMember was, final @Nullable ApiMember now) {
    final String type = a.name();
    if (now != null) {
      same(type, was, now);
    } else {
      final ApiMember parents = inherited(b, was);
      if (parents == null) {
        gone(b, was);
      } else {
        // A built caller still finds the member, in the parent: compare with that one.
        same(type, was, parents);
      }
    }
  }

  private void gone(final ApiType b, final ApiMember was) {
    final String name = was.name();
    final ApiMember renamed =
        b.members().values().stream().filter(m -> m.name().equals(name)).findFirst().orElse(null);
    if (renamed == null) {
      add(Level.BINARY, b.name(), name, "removed: `" + was.declaration() + "`");
    } else {
      add(
          Level.BINARY,
          b.name(),
          name,
          "signature changed: was `"
              + was.declaration()
              + "`, now `"
              + renamed.declaration()
              + "` (callers must be rebuilt, and may need editing)");
    }
  }

  /** The same member in a type this one extends or implements, when the library has it. */
  private @Nullable ApiMember inherited(final ApiType type, final ApiMember member) {
    ApiMember found = null;
    if (!"<init>".equals(member.name())) {
      for (final String parent : ancestors(type)) {
        final ApiType ancestor = current.get(parent);
        if (ancestor != null && ancestor.members().containsKey(member.key())) {
          found = ancestor.members().get(member.key());
        }
      }
    }
    return found;
  }

  private void added(final ApiType a, final ApiType b, final ApiMember member) {
    final String name = member.name();
    // A member whose every earlier form is gone was reported above as a changed signature.
    final boolean replaced =
        a.hasNamed(name)
            && a.members().values().stream()
                .noneMatch(m -> m.name().equals(name) && b.members().containsKey(m.key()));
    if (!replaced) {
      if (member.is(ABSTRACT) && !member.is("default")) {
        add(
            Level.SOURCE,
            a.name(),
            name,
            "new abstract method `"
                + member.declaration()
                + "`: "
                + ("interface".equals(b.kind()) ? "implementers" : "subclasses")
                + " no longer compile (and fail with AbstractMethodError when it is called)");
      } else {
        add(Level.SAFE, a.name(), name, "added `" + member.declaration() + "`");
      }
    }
  }

  private void same(final String type, final ApiMember a, final ApiMember b) {
    final String name = a.name();
    final String now = ": `" + b.declaration() + "`";
    if (a.is(PUBLIC) && !b.is(PUBLIC)) {
      add(Level.BINARY, type, name, "less access" + now);
    }
    if (a.is(STATIC) != b.is(STATIC)) {
      add(
          Level.BINARY,
          type,
          name,
          "static changed: callers fail with IncompatibleClassChangeError" + now);
    }
    if (b.is(FINAL) && !a.is(FINAL)) {
      add(
          Level.BINARY,
          type,
          name,
          (a.method() ? "now final: overriders no longer load" : "field now final: writers fail")
              + now);
    }
    if (b.is(ABSTRACT) && !a.is(ABSTRACT)) {
      add(Level.BINARY, type, name, "now abstract" + now);
    }
    thrown(type, a, b);
    if (!Objects.equals(a.generics(), b.generics())) {
      add(
          Level.SOURCE,
          type,
          name,
          "generic types changed" + now + " (it links as before; callers may not compile)");
    }
    if (a.constant() != null && !a.constant().equals(b.constant())) {
      findings.add(
          new Finding(
              Level.BEHAVIOUR,
              type,
              name,
              "constant changed from "
                  + a.constant()
                  + " to "
                  + b.constant()
                  + ": its old value is compiled into every caller until that caller is rebuilt",
              true));
    } else if (a.code() != null && b.code() != null && !a.code().equals(b.code())) {
      add(Level.BEHAVIOUR, type, name, "code changed" + now);
    }
  }

  private void thrown(final String type, final ApiMember a, final ApiMember b) {
    final Set<String> more = new TreeSet<>(b.thrown());
    more.removeAll(a.thrown());
    final Set<String> fewer = new TreeSet<>(a.thrown());
    fewer.removeAll(b.thrown());
    if (!more.isEmpty()) {
      add(
          Level.SOURCE,
          type,
          a.name(),
          "now throws "
              + String.join(", ", more)
              + ": callers must catch or declare it (if it is a checked exception)");
    }
    if (!fewer.isEmpty()) {
      add(
          Level.SOURCE,
          type,
          a.name(),
          "no longer throws "
              + String.join(", ", fewer)
              + ": a caller's catch of a checked exception nothing throws does not compile");
    }
  }
}
