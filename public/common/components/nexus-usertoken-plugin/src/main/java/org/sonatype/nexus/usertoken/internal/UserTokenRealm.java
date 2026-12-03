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

import org.sonatype.nexus.common.Description;
import org.sonatype.nexus.security.UserPrincipalsHelper;
import org.sonatype.nexus.security.user.UserNotFoundException;

import jakarta.inject.Provider;
import jakarta.servlet.http.HttpServletRequest;
import org.apache.shiro.authc.AuthenticationException;
import org.apache.shiro.authc.AuthenticationInfo;
import org.apache.shiro.authc.AuthenticationToken;
import org.apache.shiro.authc.SimpleAuthenticationInfo;
import org.apache.shiro.authc.UsernamePasswordToken;
import org.apache.shiro.realm.AuthenticatingRealm;
import org.apache.shiro.subject.PrincipalCollection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Authenticates a user token (name code as user name, pass code as password) as the user it belongs to. The token
 * carries the principals of the user's original realm, so that realm keeps authorizing the user.
 */
@Component
@Qualifier(UserTokenRealm.NAME)
@Description("User Token Realm")
public class UserTokenRealm
    extends AuthenticatingRealm
{
  public static final String NAME = "User-Token-Realm";

  /**
   * Request attribute set when the request authenticated with a user token.
   */
  public static final String USER_TOKEN_AUTH = UserTokenRealm.class.getName() + ".AUTHENTICATED";

  private static final String UI_SESSION_PATH = "/service/rapture/session";

  private static final Logger log = LoggerFactory.getLogger(UserTokenRealm.class);

  private final UserTokenService userTokens;

  private final UserPrincipalsHelper principalsHelper;

  private final Provider<HttpServletRequest> requestProvider;

  @Autowired
  public UserTokenRealm(
      final UserTokenService userTokens,
      final UserPrincipalsHelper principalsHelper,
      final Provider<HttpServletRequest> requestProvider)
  {
    this.userTokens = requireNonNull(userTokens);
    this.principalsHelper = requireNonNull(principalsHelper);
    this.requestProvider = requireNonNull(requestProvider);
    setName(NAME);
    // a reset token must stop working at once
    setAuthenticationCachingEnabled(false);
  }

  @Override
  public boolean supports(final AuthenticationToken token) {
    return token instanceof UsernamePasswordToken;
  }

  @Override
  protected AuthenticationInfo doGetAuthenticationInfo(final AuthenticationToken token) {
    if (isUiSignIn()) {
      return null;
    }
    UsernamePasswordToken upToken = (UsernamePasswordToken) token;
    return userTokens.authenticate(upToken.getUsername(), upToken.getPassword())
        .filter(this::isActive)
        .map(principals -> new SimpleAuthenticationInfo(principals, upToken.getPassword()))
        .orElse(null);
  }

  @Override
  protected void assertCredentialsMatch(final AuthenticationToken token, final AuthenticationInfo info)
      throws AuthenticationException
  {
    super.assertCredentialsMatch(token, info);
    try {
      requestProvider.get().setAttribute(USER_TOKEN_AUTH, Boolean.TRUE);
    }
    catch (RuntimeException e) {
      log.trace("No request to mark as user token authenticated", e);
    }
  }

  /**
   * A UI session would keep working after the token it was started with is reset.
   */
  private boolean isUiSignIn() {
    try {
      return UI_SESSION_PATH.equals(requestProvider.get().getServletPath());
    }
    catch (RuntimeException e) {
      log.trace("Not on a request thread", e);
      return false;
    }
  }

  private boolean isActive(final PrincipalCollection principals) {
    try {
      return principalsHelper.getUserStatus(principals).isActive();
    }
    catch (UserNotFoundException e) {
      log.debug("User of a user token not found: {}", principals.getPrimaryPrincipal(), e);
      return false;
    }
  }
}
