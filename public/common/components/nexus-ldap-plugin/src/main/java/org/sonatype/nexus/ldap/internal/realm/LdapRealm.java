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
package org.sonatype.nexus.ldap.internal.realm;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Collection;
import java.util.Optional;

import javax.naming.NamingException;

import org.sonatype.nexus.common.Description;
import org.sonatype.nexus.common.event.EventAware;
import org.sonatype.nexus.ldap.internal.LdapCacheInvalidatedEvent;
import org.sonatype.nexus.ldap.internal.LdapManager;
import org.sonatype.nexus.ldap.internal.LdapUser;
import org.sonatype.nexus.security.authz.PermissionCachingAuthorizingRealm;
import org.sonatype.nexus.security.authz.PrincipalPermissionsCacheFactory;

import com.google.common.eventbus.AllowConcurrentEvents;
import com.google.common.eventbus.Subscribe;
import org.apache.shiro.authc.AuthenticationException;
import org.apache.shiro.authc.AuthenticationInfo;
import org.apache.shiro.authc.AuthenticationToken;
import org.apache.shiro.authc.IncorrectCredentialsException;
import org.apache.shiro.authc.SimpleAuthenticationInfo;
import org.apache.shiro.authc.UsernamePasswordToken;
import org.apache.shiro.authz.AuthorizationInfo;
import org.apache.shiro.authz.SimpleAuthorizationInfo;
import org.apache.shiro.cache.Cache;
import org.apache.shiro.subject.PrincipalCollection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Authenticates users against the configured LDAP servers and grants them their LDAP groups as roles. Roles assigned
 * to LDAP users in Package Hub are added by the local authorizing realm.
 * <p>
 * Successful logins are cached (keyed by username) holding only a salted hash of the password, so repeated
 * requests from build tools do not bind to LDAP every time.
 */
@Component
@Qualifier(LdapRealm.NAME)
@Description("LDAP Realm")
public class LdapRealm
    extends PermissionCachingAuthorizingRealm
    implements EventAware
{
  public static final String NAME = "LdapRealm";

  private final LdapManager ldapManager;

  private final byte[] salt = new byte[16];

  @Autowired
  public LdapRealm(
      final LdapManager ldapManager,
      final PrincipalPermissionsCacheFactory principalPermissionsCacheFactory)
  {
    super(NAME, principalPermissionsCacheFactory);
    this.ldapManager = requireNonNull(ldapManager);
    new SecureRandom().nextBytes(salt);
    setAuthenticationCachingEnabled(true);
    setCredentialsMatcher((token, info) -> MessageDigest.isEqual(hash(((UsernamePasswordToken) token).getPassword()),
        (byte[]) info.getCredentials()));
  }

  @Override
  public boolean supports(final AuthenticationToken token) {
    return token instanceof UsernamePasswordToken;
  }

  @Override
  protected AuthenticationInfo doGetAuthenticationInfo(final AuthenticationToken token) {
    UsernamePasswordToken upToken = (UsernamePasswordToken) token;
    Optional<LdapUser> user;
    try {
      user = ldapManager.authenticate(upToken.getUsername(), upToken.getPassword());
    }
    catch (NamingException e) {
      throw new AuthenticationException("LDAP authentication of " + upToken.getUsername() + " failed", e);
    }
    if (user.isEmpty()) {
      throw new IncorrectCredentialsException("LDAP authentication of " + upToken.getUsername() + " failed");
    }
    return new SimpleAuthenticationInfo(user.get().username(), hash(upToken.getPassword()), getName());
  }

  /**
   * A cached login that does not match may just be stale (the password changed in LDAP), so LDAP decides.
   */
  @Override
  protected void assertCredentialsMatch(final AuthenticationToken token, final AuthenticationInfo info) {
    if (getCredentialsMatcher().doCredentialsMatch(token, info)) {
      return;
    }
    AuthenticationInfo fresh = doGetAuthenticationInfo(token);
    Cache<Object, AuthenticationInfo> cache = getAuthenticationCache();
    if (cache != null) {
      cache.put(getAuthenticationCacheKey(token), fresh);
    }
  }

  @Override
  protected AuthorizationInfo doGetAuthorizationInfo(final PrincipalCollection principals) {
    Collection<?> ours = principals.fromRealm(getName());
    if (ours.isEmpty()) {
      return null;
    }
    return ldapManager.getUser(String.valueOf(ours.iterator().next()))
        .map(user -> new SimpleAuthorizationInfo(user.membership()))
        .orElse(null);
  }

  @AllowConcurrentEvents
  @Subscribe
  public void on(final LdapCacheInvalidatedEvent event) {
    clear(getAuthenticationCache());
    clear(getAuthorizationCache());
    invalidatePrincipalPermissions();
  }

  private static void clear(final Cache<?, ?> cache) {
    if (cache != null) {
      cache.clear();
    }
  }

  private byte[] hash(final char[] password) {
    if (password == null) {
      return new byte[0];
    }
    ByteBuffer encoded = StandardCharsets.UTF_8.encode(CharBuffer.wrap(password));
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      digest.update(salt);
      digest.update(encoded);
      return digest.digest();
    }
    catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
    finally {
      Arrays.fill(encoded.array(), (byte) 0);
    }
  }
}
