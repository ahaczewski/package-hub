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

import java.io.IOException;
import java.io.InputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import javax.naming.NamingException;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import org.sonatype.nexus.common.event.EventManager;
import org.sonatype.nexus.crypto.secrets.Secret;
import org.sonatype.nexus.ldap.internal.persist.LdapServer;
import org.sonatype.nexus.ldap.internal.persist.LdapServerStore;
import org.sonatype.nexus.ldap.internal.realm.LdapRealm;
import org.sonatype.nexus.security.authz.PrincipalPermissionsCache;
import org.sonatype.nexus.security.authz.PrincipalPermissionsCacheFactory;
import org.sonatype.nexus.ssl.TrustStore;

import org.apache.shiro.authc.AuthenticationException;
import org.apache.shiro.authc.AuthenticationInfo;
import org.apache.shiro.authc.SimpleAuthenticationInfo;
import org.apache.shiro.authc.UsernamePasswordToken;
import org.apache.shiro.authz.AuthorizationInfo;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Runs the LDAP lookups, authentication and the realm against a real OpenLDAP server (with the memberOf overlay).
 */
public class LdapManagerTest
{
  private static final String ADMIN_DN = "cn=admin,dc=example,dc=org";

  private static GenericContainer<?> ldap;

  private static SSLContext trustingLdapCa;

  private final List<LdapServer> servers = new ArrayList<>();

  private LdapManager underTest;

  @BeforeClass
  public static void startLdap() throws Exception {
    ldap = new GenericContainer<>("osixia/openldap:1.5.0")
        .withCreateContainerCmdModifier(cmd -> cmd.withHostName("localhost"))
        .withEnv("LDAP_ADMIN_PASSWORD", "admin")
        .withEnv("LDAP_TLS_VERIFY_CLIENT", "never")
        .withCopyFileToContainer(MountableFile.forClasspathResource("org/sonatype/nexus/ldap/internal/data.ldif"),
            "/container/service/slapd/assets/config/bootstrap/ldif/custom/50-data.ldif")
        .withCommand("--copy-service")
        .withExposedPorts(389, 636)
        .waitingFor(Wait.forLogMessage(".*slapd starting.*", 1).withStartupTimeout(Duration.ofMinutes(2)));
    ldap.start();
    trustingLdapCa = ldap.copyFileFromContainer("/container/run/service/:ssl-tools/assets/default-ca/default-ca.pem",
        LdapManagerTest::sslContextTrusting);
  }

  @AfterClass
  public static void stopLdap() {
    if (ldap != null) {
      ldap.stop();
    }
  }

  @Before
  public void setUp() {
    LdapServerStore store = mock(LdapServerStore.class);
    when(store.browse()).thenAnswer(invocation -> servers);
    TrustStore trustStore = mock(TrustStore.class);
    when(trustStore.getSSLContext()).thenAnswer(invocation -> trustingLdapCa);
    underTest = new LdapManager(store, trustStore, mock(EventManager.class), 600);
  }

  @Test
  public void authenticatesWithDynamicGroups() throws Exception {
    servers.add(server("dynamic", 389, "ldap"));

    LdapUser alice = underTest.authenticate("alice", "alicepw".toCharArray()).orElseThrow();

    assertThat(alice.dn(), is("uid=alice,ou=people,dc=example,dc=org"));
    assertThat(alice.realName(), is("Alice Liddell"));
    assertThat(alice.email(), is("alice@example.org"));
    assertThat(alice.membership(), contains("developers"));
    assertThat(underTest.authenticate("bob", "bobpw".toCharArray()).orElseThrow().membership(), empty());
  }

  @Test
  public void rejectsWrongPasswordsUnknownUsersAndFilterInjection() throws Exception {
    servers.add(server("dynamic", 389, "ldap"));

    assertThat(underTest.authenticate("alice", "wrong".toCharArray()), is(Optional.empty()));
    assertThat(underTest.authenticate("alice", new char[0]), is(Optional.empty()));
    assertThat(underTest.authenticate("nobody", "alicepw".toCharArray()), is(Optional.empty()));
    assertThat(underTest.authenticate("*", "alicepw".toCharArray()), is(Optional.empty()));
    assertThat(underTest.authenticate("alice)(uid=*", "alicepw".toCharArray()), is(Optional.empty()));
    assertThat(underTest.getUser("*"), is(Optional.empty()));
    assertThat(underTest.findUser("nobody"), is(Optional.empty()));
  }

  @Test
  public void staticGroupsByDnAndByUsername() throws Exception {
    LdapServer byDn = server("static", 389, "ldap");
    byDn.setGroupType("static");
    byDn.setGroupBaseDn("ou=groups");
    byDn.setGroupObjectClass("groupOfUniqueNames");
    byDn.setGroupIdAttribute("cn");
    byDn.setGroupMemberAttribute("uniqueMember");
    byDn.setGroupMemberFormat("${dn}");
    servers.add(byDn);
    assertThat(underTest.getUser("alice").orElseThrow().membership(), contains("developers"));
    assertThat(underTest.listGroups(), contains("developers"));

    LdapServer byUsername = byDn.copy();
    byUsername.setGroupObjectClass("posixGroup");
    byUsername.setGroupMemberAttribute("memberUid");
    byUsername.setGroupMemberFormat("${username}");
    servers.clear();
    servers.add(byUsername);
    underTest.clearCache();
    assertThat(underTest.getUser("bob").orElseThrow().membership(), contains("ops"));
    assertThat(underTest.getUser("alice").orElseThrow().membership(), empty());
  }

  @Test
  public void looksUpASingleGroupByItsExactName() {
    LdapServer staticGroups = server("static", 389, "ldap");
    staticGroups.setGroupType("static");
    staticGroups.setGroupBaseDn("ou=groups");
    staticGroups.setGroupObjectClass("groupOfUniqueNames");
    staticGroups.setGroupIdAttribute("cn");
    staticGroups.setGroupMemberAttribute("uniqueMember");
    servers.add(staticGroups);
    assertThat(underTest.hasGroup("developers"), is(true));
    assertThat(underTest.hasGroup("Developers"), is(false));
    assertThat(underTest.hasGroup("develop*"), is(false));
    assertThat(underTest.hasGroup("ops"), is(false));

    servers.set(0, server("dynamic", 389, "ldap"));
    underTest.clearCache();
    assertThat(underTest.hasGroup("developers"), is(true));
    assertThat(underTest.hasGroup("ops"), is(false));
  }

  @Test
  public void aFailedGroupListingIsNotCached() {
    LdapServer flaky = server("flaky", 389, "ldap");
    int port = flaky.getPort();
    flaky.setPort(1);
    servers.add(flaky);
    assertThat(underTest.listGroups(), empty());

    flaky.setPort(port);
    assertThat(underTest.listGroups(), contains("developers"));
  }

  @Test
  public void aServerThatStopsAnsweringIsSkippedAfterItsTimeouts() throws Exception {
    try (ServerSocket silent = new ServerSocket(0)) {
      Thread acceptor = new Thread(() -> {
        List<Socket> held = new ArrayList<>();
        try {
          while (true) {
            held.add(silent.accept());
          }
        }
        catch (IOException e) {
          // the test is over
        }
      });
      acceptor.setDaemon(true);
      acceptor.start();
      LdapServer hung = server("hung", 389, "ldap");
      hung.setHost("127.0.0.1");
      hung.setPort(silent.getLocalPort());
      hung.setConnectionTimeout(1);
      hung.setMaxIncidentsCount(1);
      servers.add(hung);
      servers.add(server("up", 389, "ldap"));

      assertThat(underTest.authenticate("alice", "alicepw".toCharArray()).orElseThrow().server(), is("up"));
      long start = System.nanoTime();
      assertThat(underTest.authenticate("bob", "bobpw".toCharArray()).orElseThrow().server(), is("up"));
      assertThat(Duration.ofNanos(System.nanoTime() - start).toMillis() < 900, is(true));
    }
  }

  @Test
  public void aServerThatCannotBeUsedDoesNotStopTheOthers() throws Exception {
    LdapServer broken = server("broken", 389, "ldap");
    Secret undecryptable = mock(Secret.class);
    when(undecryptable.decrypt()).thenThrow(new IllegalStateException("cannot decrypt"));
    broken.setAuthPasswordSecret(undecryptable);
    servers.add(broken);
    servers.add(server("up", 389, "ldap"));

    assertThat(underTest.authenticate("alice", "alicepw".toCharArray()).orElseThrow().server(), is("up"));
    assertThat(underTest.listGroups(), contains("developers"));
  }

  @Test
  public void comparesThePasswordAttributeWhenConfigured() throws Exception {
    LdapServer server = server("compare", 389, "ldap");
    server.setUserPasswordAttribute("userPassword");
    servers.add(server);

    assertThat(underTest.authenticate("carol", "carolpw".toCharArray()).isPresent(), is(true));
    assertThat(underTest.authenticate("carol", "nope".toCharArray()).isPresent(), is(false));
    assertThat(underTest.authenticate("alice", "alicepw".toCharArray()).isPresent(), is(true));
  }

  @Test
  public void searchesUsersByPrefixAndListsDynamicGroups() {
    servers.add(server("dynamic", 389, "ldap"));

    assertThat(underTest.searchUsers("a", 10).stream().map(LdapUser::username).toList(), contains("alice"));
    assertThat(underTest.searchUsers(null, 10).stream().map(LdapUser::username).toList(),
        containsInAnyOrder("alice", "bob", "carol"));
    assertThat(underTest.searchUsers("*", 10), empty());
    assertThat(underTest.listGroups(), contains("developers"));
  }

  @Test
  public void failsOverToTheNextServerAndSkipsAServerThatKeepsFailing() throws Exception {
    LdapServer down = server("down", 389, "ldap");
    down.setHost("127.0.0.1");
    down.setPort(1);
    down.setConnectionTimeout(1);
    down.setMaxIncidentsCount(1);
    down.setConnectionRetryDelay(300);
    servers.add(down);
    servers.add(server("up", 389, "ldap"));

    assertThat(underTest.authenticate("alice", "alicepw".toCharArray()).orElseThrow().server(), is("up"));
    assertThat(underTest.authenticate("bob", "bobpw".toCharArray()).orElseThrow().server(), is("up"));
  }

  @Test
  public void reportsAnUnreachableDirectoryInsteadOfAWrongPassword() {
    LdapServer down = server("down", 389, "ldap");
    down.setHost("127.0.0.1");
    down.setPort(1);
    servers.add(down);

    assertThrows(NamingException.class, () -> underTest.authenticate("alice", "alicepw".toCharArray()));
    assertThrows(NamingException.class, () -> underTest.findUser("alice"));
    assertThat(underTest.getUser("alice"), is(Optional.empty()));
  }

  @Test
  public void aConfigurationChangeDuringALoadIsNotHiddenByTheStaleResult() {
    servers.add(server("old", 389, "ldap"));
    LdapServerStore store = mock(LdapServerStore.class);
    LdapManager manager = new LdapManager(store, mock(TrustStore.class), mock(EventManager.class), 600);
    when(store.browse()).thenAnswer(invocation -> {
      List<LdapServer> before = List.copyOf(servers);
      servers.set(0, server("new", 389, "ldap"));
      manager.clearCache();
      return before;
    }).thenAnswer(invocation -> servers);

    assertThat(manager.servers().get(0).getName(), is("old"));
    assertThat(manager.servers().get(0).getName(), is("new"));
  }

  @Test
  public void aServerWaitingForItsRetryDelayIsStillReportedAsUnreachable() {
    LdapServer down = server("down", 389, "ldap");
    down.setHost("127.0.0.1");
    down.setPort(1);
    down.setMaxIncidentsCount(1);
    down.setConnectionRetryDelay(300);
    servers.add(down);

    assertThrows(NamingException.class, () -> underTest.authenticate("alice", "alicepw".toCharArray()));
    assertThrows(NamingException.class, () -> underTest.authenticate("alice", "alicepw".toCharArray()));
    assertThrows(NamingException.class, () -> underTest.findUser("alice"));
  }

  @Test
  public void ldapsTrustsTheNexusTrustStoreAndVerifiesTheHostname() throws Exception {
    LdapServer trusted = server("ldaps", 636, "ldaps");
    trusted.setUseTrustStore(true);
    underTest.verifyConnection(trusted, "admin".toCharArray());

    LdapServer jvmTrust = trusted.copy();
    jvmTrust.setUseTrustStore(false);
    assertThrows(NamingException.class, () -> underTest.verifyConnection(jvmTrust, "admin".toCharArray()));

    LdapServer wrongName = trusted.copy();
    wrongName.setHost("127.0.0.1");
    assertThrows(NamingException.class, () -> underTest.verifyConnection(wrongName, "admin".toCharArray()));
  }

  @Test
  public void verifiesUnsavedDefinitions() throws Exception {
    LdapServer candidate = server("candidate", 389, "ldap");

    assertThat(underTest.verifyUserMapping(candidate, "admin".toCharArray()).stream().map(LdapUser::username)
        .toList(), hasItem("alice"));
    assertThat(underTest.verifyLogin(candidate, "admin".toCharArray(), "alice", "alicepw".toCharArray()), is(true));
    assertThat(underTest.verifyLogin(candidate, "admin".toCharArray(), "alice", "x".toCharArray()), is(false));
    assertThrows(NamingException.class, () -> underTest.verifyConnection(candidate, "bad".toCharArray()));
  }

  @Test
  public void realmAuthenticatesAndGrantsGroupsAsRoles() {
    servers.add(server("dynamic", 389, "ldap"));
    PrincipalPermissionsCacheFactory cacheFactory = mock(PrincipalPermissionsCacheFactory.class);
    when(cacheFactory.create(any())).thenReturn(mock(PrincipalPermissionsCache.class));
    TestRealm realm = new TestRealm(underTest, cacheFactory);

    AuthenticationInfo info = realm.getAuthenticationInfo(new UsernamePasswordToken("alice", "alicepw"));
    assertThat(info.getPrincipals().getPrimaryPrincipal(), is("alice"));
    assertThat(realm.authorization(info).getRoles(), contains("developers"));
    assertThrows(AuthenticationException.class,
        () -> realm.getAuthenticationInfo(new UsernamePasswordToken("alice", "wrong")));
    assertThrows(AuthenticationException.class,
        () -> realm.getAuthenticationInfo(new UsernamePasswordToken("alice", "")));
    assertThat(realm.authorization(new SimpleAuthenticationInfo("alice", "x", "other")),
        is(nullValue()));
  }

  private static class TestRealm
      extends LdapRealm
  {
    TestRealm(final LdapManager ldapManager, final PrincipalPermissionsCacheFactory cacheFactory) {
      super(ldapManager, cacheFactory);
    }

    AuthorizationInfo authorization(final AuthenticationInfo info) {
      return doGetAuthorizationInfo(info.getPrincipals());
    }
  }

  private static LdapServer server(final String name, final int containerPort, final String protocol) {
    LdapServer server = new LdapServer();
    server.setName(name);
    server.setProtocol(protocol);
    server.setHost("localhost");
    server.setPort(ldap.getMappedPort(containerPort));
    server.setSearchBase("dc=example,dc=org");
    server.setAuthScheme("simple");
    server.setAuthUsername(ADMIN_DN);
    server.setAuthPasswordSecret(secret("admin"));
    server.setConnectionTimeout(5);
    server.setConnectionRetryDelay(300);
    server.setMaxIncidentsCount(3);
    server.setUserBaseDn("ou=people");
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

  private static SSLContext sslContextTrusting(final InputStream caCertificate) throws Exception {
    KeyStore keyStore = KeyStore.getInstance(KeyStore.getDefaultType());
    keyStore.load(null, null);
    keyStore.setCertificateEntry("ldap-ca", CertificateFactory.getInstance("X.509").generateCertificate(caCertificate));
    TrustManagerFactory trustManagers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
    trustManagers.init(keyStore);
    SSLContext context = SSLContext.getInstance("TLS");
    context.init(null, trustManagers.getTrustManagers(), null);
    return context;
  }
}
