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

import java.util.Optional;

import org.sonatype.nexus.security.UserPrincipalsHelper;
import org.sonatype.nexus.security.user.UserStatus;

import jakarta.servlet.http.HttpServletRequest;
import org.apache.shiro.authc.UsernamePasswordToken;
import org.apache.shiro.subject.PrincipalCollection;
import org.apache.shiro.subject.SimplePrincipalCollection;
import org.junit.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class UserTokenRealmTest
{
  private final HttpServletRequest request = mock(HttpServletRequest.class);

  @Test
  public void aTokenAuthenticatesRequestsButDoesNotStartUiSessions() throws Exception {
    PrincipalCollection alice = new SimplePrincipalCollection("alice", "OAuth2Realm");
    UserTokenService userTokens = mock(UserTokenService.class);
    when(userTokens.authenticate(any(), any())).thenReturn(Optional.of(alice));
    UserPrincipalsHelper helper = mock(UserPrincipalsHelper.class);
    when(helper.getUserStatus(alice)).thenReturn(UserStatus.active);
    UserTokenRealm underTest = new UserTokenRealm(userTokens, helper, () -> request);
    UsernamePasswordToken token = new UsernamePasswordToken("name", "pass");

    when(request.getServletPath()).thenReturn("/repository");
    assertThat(underTest.doGetAuthenticationInfo(token), is(notNullValue()));

    when(request.getServletPath()).thenReturn("/service/rapture/session");
    assertThat(underTest.doGetAuthenticationInfo(token), is(nullValue()));
  }

  @Test
  public void contentIsEveryPathThatServesRepositories() {
    for (String path : new String[]{"/repository/a/b", "/v2", "/v2/a", "/content/repositories/a", "/service/local/a"}) {
      assertThat(path, ProtectContentListener.isContent(path), is(true));
    }
    for (String path : new String[]{"/", "/service/rest/v1/status", "/service/rapture/session", "/v2x"}) {
      assertThat(path, ProtectContentListener.isContent(path), is(false));
    }
  }
}
