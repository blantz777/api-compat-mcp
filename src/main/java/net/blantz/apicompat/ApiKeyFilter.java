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

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.web.filter.OncePerRequestFilter;

/** Lets a request through only when it carries the server's key. */
public class ApiKeyFilter extends OncePerRequestFilter {

  private final byte[] apiKey;
  private final String headerName;

  /**
   * Creates the filter.
   *
   * @param apiKey the key a request must carry
   * @param headerName the header it travels in
   */
  public ApiKeyFilter(final String apiKey, final String headerName) {
    super();
    this.apiKey = apiKey.getBytes(StandardCharsets.UTF_8);
    this.headerName = headerName;
  }

  @Override
  protected void doFilterInternal(
      final HttpServletRequest request,
      final HttpServletResponse response,
      final FilterChain filterChain)
      throws ServletException, IOException {
    final String provided = request.getHeader(headerName);
    final byte[] given = provided == null ? new byte[0] : provided.getBytes(StandardCharsets.UTF_8);
    if (MessageDigest.isEqual(apiKey, given)) {
      filterChain.doFilter(request, response);
    } else {
      response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
      response.setContentType("application/json");
      response
          .getWriter()
          .write("{\"error\":\"unauthorized: missing or invalid " + headerName + " header\"}");
    }
  }
}
