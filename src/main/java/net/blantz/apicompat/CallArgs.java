/*
 * Copyright 2026 Brian Lantz
 * SPDX-License-Identifier: Apache-2.0
 */
package net.blantz.apicompat;

import com.fasterxml.jackson.databind.JsonNode;

/** The arguments of one tool call, read leniently: models send numbers as text and the reverse. */
final class CallArgs {

  private final JsonNode raw;

  /**
   * Wraps a call's arguments.
   *
   * @param raw the {@code arguments} object of a {@code tools/call}
   */
  CallArgs(final JsonNode raw) {
    this.raw = raw;
  }

  /**
   * Whether an argument was given with a value.
   *
   * @param name the argument's name
   * @return {@code false} when it is absent, null or blank text
   */
  boolean has(final String name) {
    final JsonNode value = raw.path(name);
    return !value.isMissingNode()
        && !value.isNull()
        && !(value.isTextual() && value.asText().isBlank());
  }

  /**
   * The raw value.
   *
   * @param name the argument's name
   * @return the value, a missing node when absent
   */
  JsonNode node(final String name) {
    return raw.path(name);
  }

  /**
   * An argument as text.
   *
   * @param name the argument's name
   * @return its text, stripped; the empty string when absent
   */
  String text(final String name) {
    return has(name) ? raw.path(name).asText().strip() : "";
  }

  /**
   * An argument that must be there.
   *
   * @param name the argument's name
   * @return its text
   * @throws IllegalArgumentException when it is missing
   */
  String need(final String name) {
    if (!has(name)) {
      throw new IllegalArgumentException("Missing argument: " + name);
    }
    return text(name);
  }

  /**
   * An argument as a whole number.
   *
   * @param name the argument's name
   * @param fallback the value when it is absent
   * @return the number
   * @throws IllegalArgumentException when it is there and is not a whole number
   */
  long number(final String name, final long fallback) {
    long number = fallback;
    if (has(name)) {
      try {
        number = Long.parseLong(text(name));
      } catch (NumberFormatException e) {
        throw new IllegalArgumentException(name + " must be a whole number, not " + text(name), e);
      }
    }
    return number;
  }

  /**
   * An argument as yes or no.
   *
   * @param name the argument's name
   * @return {@code true} only for true or the text {@code true}
   */
  boolean flag(final String name) {
    return raw.path(name).asBoolean(false);
  }
}
