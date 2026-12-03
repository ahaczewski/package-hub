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

import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.annotation.Nullable;

import org.sonatype.nexus.common.event.EventManager;
import org.sonatype.nexus.security.authc.apikey.ApiKey;
import org.sonatype.nexus.security.authc.apikey.ApiKeyService;
import org.sonatype.nexus.security.token.BearerTokenRealm;
import org.sonatype.nexus.security.usertoken.event.UserTokenFormatTokensResetEvent;

import org.apache.shiro.subject.PrincipalCollection;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * User tokens: a name code and pass code pair per user, usable as basic auth credentials by clients that cannot do a
 * browser login. A token is an API key in the {@link #DOMAIN} domain whose first half is the name code and second half
 * the pass code, so the key store can look up the user by name code and compare the pass code in constant time.
 */
@Component
public class UserTokenService
{
  public static final String DOMAIN = "UserToken";

  static final int CODE_LENGTH = 24;

  private final ApiKeyService apiKeys;

  private final EventManager eventManager;

  private final ObjectProvider<BearerTokenRealm> formatTokenRealms;

  private volatile Settings settings = Settings.DISABLED;

  @Autowired
  public UserTokenService(
      final ApiKeyService apiKeys,
      final EventManager eventManager,
      final ObjectProvider<BearerTokenRealm> formatTokenRealms)
  {
    this.apiKeys = requireNonNull(apiKeys);
    this.eventManager = requireNonNull(eventManager);
    this.formatTokenRealms = requireNonNull(formatTokenRealms);
  }

  public record Settings(boolean enabled, boolean protectContent, boolean expirationEnabled, int expirationDays)
  {
    static final Settings DISABLED = new Settings(false, false, false, 30);
  }

  public record Token(String nameCode, String passCode, @Nullable OffsetDateTime expires)
  {
  }

  public Settings getSettings() {
    return settings;
  }

  void setSettings(final Settings settings) {
    this.settings = requireNonNull(settings);
  }

  /**
   * The user's token, expired or not; empty when the user has none.
   */
  public Optional<Token> find(final PrincipalCollection principals) {
    return apiKeys.getApiKey(DOMAIN, principals).map(this::toToken);
  }

  /**
   * Replaces any token of the user with a new one.
   */
  public Token create(final PrincipalCollection principals) {
    apiKeys.deleteApiKey(DOMAIN, principals);
    apiKeys.createApiKey(DOMAIN, principals);
    return find(principals).orElseThrow(() -> new IllegalStateException("User token was not stored"));
  }

  public boolean isExpired(final Token token) {
    return token.expires() != null && !token.expires().isAfter(OffsetDateTime.now());
  }

  /**
   * The principals of the unexpired token with the given codes, when user tokens are enabled.
   */
  public Optional<PrincipalCollection> authenticate(@Nullable final String nameCode, @Nullable final char[] passCode) {
    if (!settings.enabled() || nameCode == null || passCode == null
        || nameCode.length() != CODE_LENGTH || passCode.length != CODE_LENGTH) {
      return Optional.empty();
    }
    char[] key = new char[CODE_LENGTH * 2];
    nameCode.getChars(0, CODE_LENGTH, key, 0);
    System.arraycopy(passCode, 0, key, CODE_LENGTH, CODE_LENGTH);
    try {
      return apiKeys.getApiKeyByToken(DOMAIN, key)
          .filter(apiKey -> !isExpired(toToken(apiKey)))
          .map(ApiKey::getPrincipals);
    }
    finally {
      Arrays.fill(key, '\0');
    }
  }

  /**
   * Deletes the user's token and the format tokens (npm, Docker, ...) the user obtained, which may have been issued in
   * exchange for the token.
   *
   * @param adminUserId the administrator resetting another user's token, {@code null} for a self-service reset
   */
  public int reset(
      final PrincipalCollection principals,
      @Nullable final String adminUserId,
      @Nullable final String adminRealm)
  {
    int deleted = apiKeys.deleteApiKey(DOMAIN, principals);
    Map<String, Integer> deletedByDomain = new LinkedHashMap<>();
    for (String domain : formatTokenDomains()) {
      deletedByDomain.put(domain, apiKeys.deleteApiKey(domain, principals));
    }
    eventManager.post(new UserTokenFormatTokensResetEvent(principals.getPrimaryPrincipal().toString(),
        principals.getRealmNames().stream().findFirst().orElse(null), deletedByDomain, adminUserId, adminRealm));
    return deleted;
  }

  /**
   * Deletes every user token and every format token.
   */
  public int resetAll() {
    int deleted = apiKeys.deleteApiKeys(DOMAIN);
    formatTokenDomains().forEach(apiKeys::deleteApiKeys);
    return deleted;
  }

  private List<String> formatTokenDomains() {
    return formatTokenRealms.stream().map(BearerTokenRealm::getName).distinct().toList();
  }

  private Token toToken(final ApiKey apiKey) {
    String key = new String(apiKey.getApiKey());
    Settings current = settings;
    OffsetDateTime expires = current.expirationEnabled() && apiKey.getCreated() != null
        ? apiKey.getCreated().plusDays(current.expirationDays())
        : null;
    return new Token(key.substring(0, CODE_LENGTH), key.substring(CODE_LENGTH), expires);
  }
}
