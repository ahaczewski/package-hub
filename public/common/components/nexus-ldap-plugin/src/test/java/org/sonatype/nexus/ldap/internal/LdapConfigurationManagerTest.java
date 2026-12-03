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
package org.sonatype.nexus.ldap.internal;

import java.util.ArrayList;
import java.util.List;

import org.sonatype.nexus.crypto.secrets.Secret;
import org.sonatype.nexus.crypto.secrets.SecretsService;
import org.sonatype.nexus.ldap.internal.persist.LdapServer;
import org.sonatype.nexus.ldap.internal.persist.LdapServerStore;
import org.sonatype.nexus.rest.ValidationErrorsException;
import org.sonatype.nexus.rest.ValidationErrorXO;

import org.apache.shiro.authz.AuthorizationException;
import org.apache.shiro.subject.Subject;
import org.apache.shiro.util.ThreadContext;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class LdapConfigurationManagerTest
{
  private final List<LdapServer> stored = new ArrayList<>();

  private final LdapServerStore store = mock(LdapServerStore.class);

  private final SecretsService secretsService = mock(SecretsService.class);

  private final LdapManager ldapManager = mock(LdapManager.class);

  private final Secret storedSecret = secret("stored");

  private LdapConfigurationManager underTest;

  @After
  public void tearDown() {
    ThreadContext.unbindSubject();
  }

  @Before
  public void setUp() {
    ThreadContext.bind(mock(Subject.class));
    when(ldapManager.servers()).thenAnswer(invocation -> stored);
    when(secretsService.encrypt(eq("ldap"), any(), any())).thenAnswer(
        invocation -> secret(new String((char[]) invocation.getArgument(1))));
    underTest = new LdapConfigurationManager(store, secretsService, ldapManager);
  }

  @Test
  public void createEncryptsThePasswordAndNeverStoresItInPlainText() {
    LdapServer server = valid("one");
    server.setAuthPassword("secret");

    LdapServer created = underTest.create(server);

    ArgumentCaptor<LdapServer> captor = ArgumentCaptor.forClass(LdapServer.class);
    verify(store).create(captor.capture());
    assertThat(captor.getValue().getAuthPassword(), is(nullValue()));
    assertThat(new String(captor.getValue().getAuthPasswordSecret().decrypt()), is("secret"));
    assertThat(created.forDisplay().getAuthPassword(), is(nullValue()));
    assertThat(created.forDisplay().getAuthPasswordSecret(), is(nullValue()));
    verify(ldapManager).clearCache();
  }

  @Test
  public void validationReportsEveryMissingField() {
    LdapServer server = new LdapServer();
    server.setAuthScheme("simple");
    server.setLdapGroupsAsRoles(true);
    server.setGroupType("static");

    ValidationErrorsException e = assertThrows(ValidationErrorsException.class, () -> underTest.create(server));

    assertThat(e.getValidationErrors().stream().map(ValidationErrorXO::getId).toList(), containsInAnyOrder(
        "name", "host", "searchBase", "userObjectClass", "userIdAttribute", "userRealNameAttribute",
        "userEmailAddressAttribute", "protocol", "port", "authUsername", "authPassword", "groupObjectClass",
        "groupIdAttribute", "groupMemberAttribute", "groupMemberFormat"));
  }

  @Test
  public void normalisesSchemeAndGroupTypeFromEitherApi() {
    LdapServer server = valid("one");
    server.setAuthScheme("DIGEST_MD5");
    server.setAuthPassword("x");
    server.setProtocol("LDAPS");
    server.setGroupType("DYNAMIC");

    underTest.validate(server, null);

    assertThat(server.getAuthScheme(), is("DIGEST-MD5"));
    assertThat(server.getProtocol(), is("ldaps"));
    assertThat(server.getGroupType(), is("dynamic"));
    assertThat(LdapConfigurationManager.normaliseScheme("simple"), is("simple"));
    assertThat(LdapConfigurationManager.normaliseScheme(null), is("none"));
  }

  @Test
  public void updateWithoutPasswordKeepsTheStoredOneOnlyForTheSameServerAndAccount() {
    stored.add(storedServer("one"));

    LdapServer sameServer = valid("one");
    underTest.update("one", sameServer);
    ArgumentCaptor<LdapServer> captor = ArgumentCaptor.forClass(LdapServer.class);
    verify(store).update(captor.capture());
    assertThat(captor.getValue().getAuthPasswordSecret(), is(storedSecret));
    verify(secretsService, never()).remove(any());

    LdapServer otherHost = valid("one");
    otherHost.setHost("evil.example.com");
    ValidationErrorsException e = assertThrows(ValidationErrorsException.class,
        () -> underTest.update("one", otherHost));
    assertThat(e.getValidationErrors().get(0).getId(), is("authPassword"));
  }

  @Test
  public void updateWithANewPasswordReplacesAndRemovesTheOldSecret() {
    stored.add(storedServer("one"));
    LdapServer server = valid("one");
    server.setAuthPassword("new");

    underTest.update("one", server);

    verify(secretsService).remove(storedSecret);
  }

  @Test
  public void verificationOnlySendsTheStoredPasswordToTheServerItBelongsTo() {
    stored.add(storedServer("one"));

    assertThat(new String(underTest.systemPassword(valid("one"), "one")), is("stored"));

    LdapServer elsewhere = valid("one");
    elsewhere.setHost("evil.example.com");
    assertThat(underTest.systemPassword(elsewhere, "one"), is(nullValue()));

    LdapServer otherAccount = valid("one");
    otherAccount.setAuthUsername("cn=someone-else");
    assertThat(underTest.systemPassword(otherAccount, "one"), is(nullValue()));
    assertThat(underTest.systemPassword(valid("one"), null), is(nullValue()));

    LdapServer typed = elsewhere.copy();
    typed.setAuthPassword("typed");
    assertThat(new String(underTest.systemPassword(typed, "one")), is("typed"));
  }

  @Test
  public void deleteRemovesTheSecretAndUnknownNamesFail() {
    stored.add(storedServer("one"));

    underTest.delete("one");

    verify(store).delete("one");
    verify(secretsService).remove(storedSecret);
    assertThrows(LdapServerNotFoundException.class, () -> underTest.delete("missing"));
  }

  @Test
  public void changeOrderNeedsEveryServerExactlyOnce() {
    stored.add(storedServer("one"));
    stored.add(storedServer("two"));

    underTest.changeOrder(List.of("two", "one"));
    verify(store).reorder(List.of("two", "one"));

    assertThrows(ValidationErrorsException.class, () -> underTest.changeOrder(List.of("two")));
    assertThrows(ValidationErrorsException.class, () -> underTest.changeOrder(List.of("two", "two")));
    assertThrows(ValidationErrorsException.class, () -> underTest.changeOrder(List.of("two", "one", "three")));
  }

  @Test
  public void verifyingWithTheStoredPasswordNeedsUpdatePermission() {
    stored.add(storedServer("one"));
    Subject reader = mock(Subject.class);
    doThrow(new AuthorizationException()).when(reader).checkPermission("nexus:ldap:update");
    ThreadContext.bind(reader);

    assertThrows(AuthorizationException.class, () -> underTest.systemPassword(valid("one"), "one"));
    LdapServer typed = valid("one");
    typed.setAuthPassword("typed");
    assertThat(new String(underTest.systemPassword(typed, "one")), is("typed"));
  }

  @Test
  public void deleteSucceedsAndClearsCachesWhenTheSecretCannotBeRemoved() {
    stored.add(storedServer("one"));
    doThrow(new IllegalStateException("boom")).when(secretsService).remove(storedSecret);

    underTest.delete("one");

    verify(store).delete("one");
    verify(ldapManager).clearCache();
  }

  @Test
  public void namesThatCollideWithApiPathsAreRejected() {
    for (String name : List.of("cache", "templates", "change-order", "verify-login", "a/b")) {
      LdapServer server = valid(name);
      server.setAuthPassword("x");
      assertThrows(name, ValidationErrorsException.class, () -> underTest.create(server));
    }
  }

  @Test
  public void namesAreUnique() {
    stored.add(storedServer("one"));
    LdapServer duplicate = valid("one");
    duplicate.setAuthPassword("x");

    assertThrows(ValidationErrorsException.class, () -> underTest.create(duplicate));
  }

  private LdapServer storedServer(final String name) {
    LdapServer server = valid(name);
    server.setId(name + "-id");
    server.setAuthPasswordSecret(storedSecret);
    return server;
  }

  private static LdapServer valid(final String name) {
    LdapServer server = new LdapServer();
    server.setName(name);
    server.setProtocol("ldap");
    server.setHost("ldap.example.org");
    server.setPort(389);
    server.setSearchBase("dc=example,dc=org");
    server.setAuthScheme("simple");
    server.setAuthUsername("cn=admin,dc=example,dc=org");
    server.setConnectionTimeout(30);
    server.setConnectionRetryDelay(300);
    server.setMaxIncidentsCount(3);
    server.setUserObjectClass("inetOrgPerson");
    server.setUserIdAttribute("uid");
    server.setUserRealNameAttribute("cn");
    server.setUserEmailAddressAttribute("mail");
    server.setLdapGroupsAsRoles(true);
    server.setGroupType("dynamic");
    server.setUserMemberOfAttribute("memberOf");
    return server;
  }

  private static Secret secret(final String value) {
    Secret secret = mock(Secret.class);
    when(secret.decrypt()).thenAnswer(invocation -> value.toCharArray());
    return secret;
  }
}
