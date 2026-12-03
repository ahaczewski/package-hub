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
package org.sonatype.nexus.usertoken.internal;

import jakarta.inject.Provider;
import jakarta.servlet.http.HttpServletRequest;
import org.apache.shiro.authc.AbstractAuthenticator;
import org.apache.shiro.authc.AuthenticationException;
import org.apache.shiro.authc.AuthenticationInfo;
import org.apache.shiro.authc.AuthenticationListener;
import org.apache.shiro.authc.AuthenticationToken;
import org.apache.shiro.authc.Authenticator;
import org.apache.shiro.authc.UsernamePasswordToken;
import org.apache.shiro.subject.PrincipalCollection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * With "protect content" on, refuses a username and password on repository content ({@code /repository/} and the
 * Docker registry API {@code /v2/}) unless they are a user token. This covers basic auth as well as the credentials
 * that {@code npm login} and {@code docker login} exchange for format tokens, so package clients cannot use real
 * passwords. Format tokens and anonymous access are unaffected.
 */
@Component
public class ProtectContentListener
    implements AuthenticationListener
{
  private final UserTokenService userTokens;

  private final Provider<HttpServletRequest> requestProvider;

  @Autowired
  public ProtectContentListener(
      final UserTokenService userTokens,
      @Qualifier("authenticator") final Authenticator authenticator,
      final Provider<HttpServletRequest> requestProvider)
  {
    this.userTokens = requireNonNull(userTokens);
    this.requestProvider = requireNonNull(requestProvider);
    // an exception thrown from onSuccess fails the sign-in, which is how this vetoes
    ((AbstractAuthenticator) authenticator).getAuthenticationListeners().add(this);
  }

  @Override
  public void onSuccess(final AuthenticationToken token, final AuthenticationInfo info) {
    UserTokenService.Settings settings = userTokens.getSettings();
    if (!settings.enabled() || !settings.protectContent() || !(token instanceof UsernamePasswordToken)) {
      return;
    }
    HttpServletRequest request;
    String path;
    try {
      request = requestProvider.get();
      // decoded and normalized, as the servlet mapping sees it; the raw URI can be percent-encoded around the check
      path = request.getServletPath() + (request.getPathInfo() == null ? "" : request.getPathInfo());
    }
    catch (RuntimeException e) {
      // not on a request thread, so not a repository request
      return;
    }
    if (isContent(path) && !Boolean.TRUE.equals(request.getAttribute(UserTokenRealm.USER_TOKEN_AUTH))) {
      throw new AuthenticationException("A user token is required for repository content");
    }
  }

  static boolean isContent(final String path) {
    return path.startsWith("/repository/") || path.equals("/v2") || path.startsWith("/v2/")
        // Nexus 2 style URLs of the same repositories
        || path.startsWith("/content/") || path.startsWith("/service/local/");
  }

  @Override
  public void onFailure(final AuthenticationToken token, final AuthenticationException e) {
    // nothing to veto
  }

  @Override
  public void onLogout(final PrincipalCollection principals) {
    // nothing to veto
  }
}
