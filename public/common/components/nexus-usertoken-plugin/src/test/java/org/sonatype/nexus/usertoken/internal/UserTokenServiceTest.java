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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import org.sonatype.nexus.common.event.EventManager;
import org.sonatype.nexus.security.authc.apikey.ApiKey;
import org.sonatype.nexus.security.authc.apikey.ApiKeyService;
import org.sonatype.nexus.security.token.BearerTokenRealm;
import org.sonatype.nexus.security.usertoken.event.UserTokenFormatTokensResetEvent;
import org.sonatype.nexus.usertoken.internal.UserTokenService.Settings;
import org.sonatype.nexus.usertoken.internal.UserTokenService.Token;

import org.apache.shiro.subject.PrincipalCollection;
import org.apache.shiro.subject.SimplePrincipalCollection;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class UserTokenServiceTest
{
  private static final PrincipalCollection ALICE = new SimplePrincipalCollection("alice", "OAuth2Realm");

  private static final PrincipalCollection BOB = new SimplePrincipalCollection("bob", "NexusAuthenticatingRealm");

  private final InMemoryApiKeys apiKeys = new InMemoryApiKeys();

  private final EventManager eventManager = mock(EventManager.class);

  private UserTokenService underTest;

  @Before
  @SuppressWarnings("unchecked")
  public void setUp() {
    BearerTokenRealm npmRealm = mock(BearerTokenRealm.class);
    when(npmRealm.getName()).thenReturn("NpmToken");
    ObjectProvider<BearerTokenRealm> realms = mock(ObjectProvider.class);
    when(realms.stream()).thenAnswer(invocation -> Stream.of(npmRealm));
    underTest = new UserTokenService(apiKeys, eventManager, realms);
    underTest.setSettings(new Settings(true, false, false, 30));
  }

  @Test
  public void tokenAuthenticatesAsItsUserOnlyWithBothCodes() {
    Token token = underTest.create(ALICE);

    assertThat(token.nameCode().length(), is(UserTokenService.CODE_LENGTH));
    assertThat(token.passCode().length(), is(UserTokenService.CODE_LENGTH));
    assertThat(token.expires(), is(nullValue()));
    assertThat(underTest.authenticate(token.nameCode(), token.passCode().toCharArray()), is(Optional.of(ALICE)));
    assertThat(underTest.authenticate(token.nameCode(), token.nameCode().toCharArray()), is(Optional.empty()));
    assertThat(underTest.authenticate(token.nameCode(), "short".toCharArray()), is(Optional.empty()));
    assertThat(underTest.authenticate("alice", "password".toCharArray()), is(Optional.empty()));
    assertThat(underTest.authenticate(null, null), is(Optional.empty()));
  }

  @Test
  public void creatingAgainReplacesTheToken() {
    Token first = underTest.create(ALICE);
    Token second = underTest.create(ALICE);

    assertThat(second.nameCode(), not(first.nameCode()));
    assertThat(underTest.authenticate(first.nameCode(), first.passCode().toCharArray()), is(Optional.empty()));
    assertThat(underTest.find(ALICE).orElseThrow().passCode(), is(second.passCode()));
  }

  @Test
  public void disabledTokensDoNotAuthenticate() {
    Token token = underTest.create(ALICE);
    underTest.setSettings(new Settings(false, false, false, 30));

    assertThat(underTest.authenticate(token.nameCode(), token.passCode().toCharArray()), is(Optional.empty()));
  }

  @Test
  public void expiredTokensDoNotAuthenticate() {
    Token token = underTest.create(ALICE);
    underTest.setSettings(new Settings(true, false, true, 1));
    assertThat(underTest.authenticate(token.nameCode(), token.passCode().toCharArray()), is(Optional.of(ALICE)));
    assertThat(underTest.isExpired(underTest.find(ALICE).orElseThrow()), is(false));

    apiKeys.age(ALICE, 2);

    assertThat(underTest.isExpired(underTest.find(ALICE).orElseThrow()), is(true));
    assertThat(underTest.authenticate(token.nameCode(), token.passCode().toCharArray()), is(Optional.empty()));
  }

  @Test
  public void resetDeletesTheTokenAndFormatTokensOfThatUserOnly() {
    Token alices = underTest.create(ALICE);
    Token bobs = underTest.create(BOB);
    apiKeys.createApiKey("NpmToken", ALICE);
    apiKeys.createApiKey("NpmToken", BOB);

    assertThat(underTest.reset(ALICE, "admin", "NexusAuthenticatingRealm"), is(1));

    assertThat(underTest.authenticate(alices.nameCode(), alices.passCode().toCharArray()), is(Optional.empty()));
    assertThat(apiKeys.getApiKey("NpmToken", ALICE), is(Optional.empty()));
    assertThat(underTest.authenticate(bobs.nameCode(), bobs.passCode().toCharArray()), is(Optional.of(BOB)));
    assertThat(apiKeys.getApiKey("NpmToken", BOB).isPresent(), is(true));
    ArgumentCaptor<UserTokenFormatTokensResetEvent> event =
        ArgumentCaptor.forClass(UserTokenFormatTokensResetEvent.class);
    verify(eventManager).post(event.capture());
    assertThat(event.getValue().getUsername(), is("alice"));
    assertThat(event.getValue().getDeletedByDomain(), is(Map.of("NpmToken", 1)));
    assertThat(event.getValue().getAdminUserId(), is("admin"));
  }

  @Test
  public void resetAllDeletesEveryTokenAndFormatToken() {
    Token alices = underTest.create(ALICE);
    underTest.create(BOB);
    apiKeys.createApiKey("NpmToken", ALICE);

    assertThat(underTest.resetAll(), is(2));

    assertThat(underTest.authenticate(alices.nameCode(), alices.passCode().toCharArray()), is(Optional.empty()));
    assertThat(apiKeys.getApiKey("NpmToken", ALICE), is(Optional.empty()));
  }

  /**
   * Behaves like the API key store: one key per domain and user, found by the whole key.
   */
  private static class InMemoryApiKeys
      implements ApiKeyService
  {
    private final List<StoredKey> keys = new ArrayList<>();

    private final UserTokenApiKeyFactory factory = new UserTokenApiKeyFactory();

    private record StoredKey(String domain, PrincipalCollection principals, char[] key, OffsetDateTime created)
        implements ApiKey
    {
      @Override
      public String getDomain() {
        return domain;
      }

      @Override
      public char[] getApiKey() {
        return key;
      }

      @Override
      public PrincipalCollection getPrincipals() {
        return principals;
      }

      @Override
      public OffsetDateTime getCreated() {
        return created;
      }
    }

    void age(final PrincipalCollection principals, final int days) {
      for (int i = 0; i < keys.size(); i++) {
        StoredKey key = keys.get(i);
        if (key.principals().equals(principals)) {
          keys.set(i, new StoredKey(key.domain(), key.principals(), key.key(), key.created().minusDays(days)));
        }
      }
    }

    @Override
    public char[] createApiKey(final String domain, final PrincipalCollection principals) {
      char[] key = factory.makeApiKey();
      keys.add(new StoredKey(domain, principals, key, OffsetDateTime.now()));
      return key;
    }

    @Override
    public Optional<ApiKey> getApiKey(final String domain, final PrincipalCollection principals) {
      return keys.stream().filter(k -> k.domain().equals(domain) && k.principals().equals(principals))
          .map(ApiKey.class::cast).findFirst();
    }

    @Override
    public Optional<ApiKey> getApiKeyByToken(final String domain, final char[] apiKey) {
      return keys.stream().filter(k -> k.domain().equals(domain) && Arrays.equals(k.key(), apiKey))
          .map(ApiKey.class::cast).findFirst();
    }

    @Override
    public int count(final String domain) {
      return (int) keys.stream().filter(k -> k.domain().equals(domain)).count();
    }

    @Override
    public int deleteApiKey(final String domain, final PrincipalCollection principals) {
      int before = keys.size();
      keys.removeIf(k -> k.domain().equals(domain) && k.principals().equals(principals));
      return before - keys.size();
    }

    @Override
    public int deleteApiKeys(final PrincipalCollection principals) {
      int before = keys.size();
      keys.removeIf(k -> k.principals().equals(principals));
      return before - keys.size();
    }

    @Override
    public int deleteApiKeys(final String domain) {
      int before = keys.size();
      keys.removeIf(k -> k.domain().equals(domain));
      return before - keys.size();
    }

    @Override
    public int deleteApiKeys(final OffsetDateTime expiration) {
      throw new UnsupportedOperationException();
    }

    @Override
    public int deleteApiKeys(final String domain, final OffsetDateTime expiration) {
      throw new UnsupportedOperationException();
    }
  }
}
