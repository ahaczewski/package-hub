/*
 * Sonatype Nexus (TM) Open Source Version
 * Copyright (c) 2008-present Sonatype, Inc.
 * All rights reserved. Includes the third-party code listed at http://links.sonatype.com/products/nexus/oss/attributions.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse Public License Version 1.0,
 * which accompanies this distribution and is available at http://www.eclipse.org/legal/epl-v10.html.
 *
 * Sonatype Nexus (TM) Professional Version is available from Sonatype, Inc. "Sonatype" and "Sonatype Nexus" are trademarks
 * of Sonatype, Inc. Apache Maven is a trademark of the Apache Software Foundation. M2eclipse is a trademark of the
 * Eclipse Foundation. All other trademarks are the property of their respective owners.
 */
package org.sonatype.nexus.oauth2.internal;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import org.sonatype.nexus.common.app.BaseUrlHolder;
import org.sonatype.nexus.common.app.WebFilterPriority;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.session.Session;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Ends the identity provider session too when a user who signed in through it signs out: the UI follows the
 * {@code Location} of the sign-out response, which points at the configured logout URL. Runs after the security filter,
 * so the session being ended is still readable.
 */
@Component
@WebFilter("/service/rapture/session")
@Order(WebFilterPriority.ANTI_CSRF + 100)
public class OidcLogoutFilter
    implements Filter
{
  private final OAuth2ConfigurationManager configuration;

  @Autowired
  public OidcLogoutFilter(final OAuth2ConfigurationManager configuration) {
    this.configuration = requireNonNull(configuration);
  }

  @Override
  public void doFilter(final ServletRequest request, final ServletResponse response, final FilterChain chain)
      throws IOException, ServletException
  {
    if (!(request instanceof HttpServletRequest httpRequest) || !"DELETE".equals(httpRequest.getMethod())) {
      chain.doFilter(request, response);
      return;
    }
    Session session = SecurityUtils.getSubject().getSession(false);
    Object idToken = session == null ? null : session.getAttribute(OidcLoginServlet.ID_TOKEN_ATTRIBUTE);
    chain.doFilter(request, response);
    if (idToken != null && response instanceof HttpServletResponse httpResponse && !httpResponse.isCommitted()) {
      logoutUrl(idToken.toString()).ifPresent(url -> httpResponse.setHeader("Location", url));
    }
  }

  private Optional<String> logoutUrl(final String idToken) {
    return configuration.get()
        .filter(settings -> !settings.idpLogoutUrl.isEmpty())
        .map(settings -> settings.idpLogoutUrl + (settings.idpLogoutUrl.contains("?") ? "&" : "?")
            + "id_token_hint=" + encode(idToken)
            + "&client_id=" + encode(settings.clientId)
            + "&post_logout_redirect_uri=" + encode(BaseUrlHolder.get() + "/"));
  }

  private static String encode(final String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }
}
