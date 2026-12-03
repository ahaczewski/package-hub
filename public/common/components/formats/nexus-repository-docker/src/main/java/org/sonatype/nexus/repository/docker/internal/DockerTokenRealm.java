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
package org.sonatype.nexus.repository.docker.internal;

import org.sonatype.nexus.common.Description;
import org.sonatype.nexus.security.UserPrincipalsHelper;
import org.sonatype.nexus.security.anonymous.AnonymousManager;
import org.sonatype.nexus.security.authc.apikey.ApiKeyService;
import org.sonatype.nexus.security.token.BearerTokenRealm;

import org.apache.shiro.authc.AuthenticationInfo;
import org.apache.shiro.authc.AuthenticationToken;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Authenticates registry bearer tokens. Tokens issued to anonymous clients stop working when anonymous access is
 * disabled.
 */
@Component
@Qualifier(DockerToken.NAME)
@Description("Docker Bearer Token Realm")
public final class DockerTokenRealm
    extends BearerTokenRealm
{
  private final AnonymousManager anonymousManager;

  @Autowired
  public DockerTokenRealm(
      final ApiKeyService keyStore,
      final UserPrincipalsHelper principalsHelper,
      @Lazy final AnonymousManager anonymousManager)
  {
    super(keyStore, principalsHelper, DockerToken.NAME);
    this.anonymousManager = requireNonNull(anonymousManager);
  }

  @Override
  protected boolean isAnonymousSupported() {
    return anonymousManager.isEnabled();
  }

  /**
   * The anonymous user stays active when anonymous access is disabled, so its tokens are refused here.
   */
  @Override
  protected AuthenticationInfo doGetAuthenticationInfo(final AuthenticationToken token) {
    AuthenticationInfo info = super.doGetAuthenticationInfo(token);
    if (info != null && !anonymousManager.isEnabled()
        && DockerSecurityFacet.isAnonymousUser(info.getPrincipals().getPrimaryPrincipal(), anonymousManager))
    {
      return null;
    }
    return info;
  }
}
