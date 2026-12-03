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

import java.util.Collection;

import org.sonatype.nexus.common.Description;
import org.sonatype.nexus.oauth2.internal.persist.OAuth2UserData;
import org.sonatype.nexus.oauth2.internal.persist.OAuth2UserStore;
import org.sonatype.nexus.security.authz.PermissionCachingAuthorizingRealm;
import org.sonatype.nexus.security.authz.PrincipalPermissionsCacheFactory;

import org.apache.shiro.authc.AuthenticationInfo;
import org.apache.shiro.authc.AuthenticationToken;
import org.apache.shiro.authc.SimpleAuthenticationInfo;
import org.apache.shiro.authc.credential.AllowAllCredentialsMatcher;
import org.apache.shiro.authz.AuthorizationInfo;
import org.apache.shiro.authz.SimpleAuthorizationInfo;
import org.apache.shiro.subject.PrincipalCollection;
import org.apache.shiro.subject.SimplePrincipalCollection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Signs in users whose identity provider sign-in the callback has already verified, and authorizes them by the groups
 * the provider reported at their last sign-in (mapped to roles like LDAP groups). Nothing but an
 * {@link OidcAuthenticationToken} created by the callback is accepted, so this realm takes no passwords.
 */
@Component
@Qualifier(OAuth2Realm.NAME)
@Description("OAuth 2.0 Realm")
public class OAuth2Realm
    extends PermissionCachingAuthorizingRealm
{
  public static final String NAME = "OAuth2Realm";

  private final OAuth2UserStore users;

  @Autowired
  public OAuth2Realm(final OAuth2UserStore users, final PrincipalPermissionsCacheFactory permissionsCacheFactory) {
    super(NAME, permissionsCacheFactory);
    this.users = requireNonNull(users);
    setAuthenticationCachingEnabled(false);
    setCredentialsMatcher(new AllowAllCredentialsMatcher());
  }

  @Override
  public boolean supports(final AuthenticationToken token) {
    return token instanceof OidcAuthenticationToken;
  }

  @Override
  protected AuthenticationInfo doGetAuthenticationInfo(final AuthenticationToken token) {
    return new SimpleAuthenticationInfo(((OidcAuthenticationToken) token).getPrincipal(), null, getName());
  }

  @Override
  protected AuthorizationInfo doGetAuthorizationInfo(final PrincipalCollection principals) {
    Collection<?> ours = principals.fromRealm(getName());
    if (ours.isEmpty()) {
      return null;
    }
    return users.read(String.valueOf(ours.iterator().next()))
        .map(OAuth2UserData::getGroupSet)
        .map(SimpleAuthorizationInfo::new)
        .orElse(null);
  }

  /**
   * Drops what is cached for the user, after their groups changed at sign-in.
   */
  public void refresh(final String userId) {
    clearCachedAuthorizationInfo(new SimplePrincipalCollection(userId, getName()));
    invalidatePrincipalPermissions();
  }
}
