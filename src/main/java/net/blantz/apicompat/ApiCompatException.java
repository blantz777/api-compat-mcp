/*
 * Copyright 2026 Brian Lantz
 * SPDX-License-Identifier: Apache-2.0
 */
package net.blantz.apicompat;

/** A comparison that cannot be made, in words the caller can act on. */
public class ApiCompatException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  /**
   * Creates the exception.
   *
   * @param message what went wrong and, where it helps, what to do
   */
  public ApiCompatException(final String message) {
    super(message);
  }

  /**
   * Creates the exception.
   *
   * @param message what went wrong
   * @param cause what caused it
   */
  public ApiCompatException(final String message, final Throwable cause) {
    super(message, cause);
  }
}
