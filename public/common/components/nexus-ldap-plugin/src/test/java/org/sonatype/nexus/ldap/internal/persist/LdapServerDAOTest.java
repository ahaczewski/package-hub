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
package org.sonatype.nexus.ldap.internal.persist;

import java.util.UUID;

import org.sonatype.nexus.crypto.secrets.Secret;
import org.sonatype.nexus.crypto.secrets.SecretsFactory;
import org.sonatype.nexus.datastore.api.DataSession;
import org.sonatype.nexus.datastore.mybatis.handlers.SecretTypeHandler;
import org.sonatype.nexus.testdb.DataSessionRule;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.sonatype.nexus.datastore.api.DataStoreManager.DEFAULT_DATASTORE_NAME;

public class LdapServerDAOTest
{
  private final SecretsFactory secretsFactory = mock(SecretsFactory.class);

  @Rule
  public DataSessionRule sessionRule =
      new DataSessionRule().access(LdapServerDAO.class).handle(new SecretTypeHandler(secretsFactory));

  private DataSession<?> session;

  private LdapServerDAO dao;

  @Before
  public void setUp() {
    session = sessionRule.openSession(DEFAULT_DATASTORE_NAME);
    dao = session.access(LdapServerDAO.class);
  }

  @After
  public void tearDown() {
    session.close();
  }

  @Test
  public void storesReadsReordersUpdatesAndDeletesServers() {
    assertThat(dao.browse(), empty());

    Secret secret = mock(Secret.class);
    when(secret.getId()).thenReturn("_1");
    when(secretsFactory.from("_1")).thenReturn(secret);
    dao.create(server("first", 0, secret));
    dao.create(server("second", 1, null));
    session.getTransaction().commit();

    assertThat(dao.browse().stream().map(LdapServer::getName).toList(), contains("first", "second"));
    LdapServer first = dao.read("first").orElseThrow();
    assertThat(first.getAuthPasswordSecret(), is(secret));
    assertThat(first.getHost(), is("ldap.example.org"));
    assertThat(first.getPort(), is(636));
    assertThat(first.isUseTrustStore(), is(true));
    assertThat(first.getGroupMemberFormat(), is("${dn}"));
    assertThat(dao.read("second").orElseThrow().getAuthPasswordSecret(), is(nullValue()));

    dao.updateOrder("second", 0);
    dao.updateOrder("first", 1);
    session.getTransaction().commit();
    assertThat(dao.browse().stream().map(LdapServer::getName).toList(), contains("second", "first"));

    first.setName("renamed");
    first.setHost("other.example.org");
    first.setAuthPasswordSecret(null);
    assertThat(dao.update(first), is(true));
    session.getTransaction().commit();
    LdapServer renamed = dao.read("renamed").orElseThrow();
    assertThat(renamed.getHost(), is("other.example.org"));
    assertThat(renamed.getAuthPasswordSecret(), is(nullValue()));
    assertThat(renamed.getOrder(), is(1));

    assertThat(dao.delete("renamed"), is(true));
    assertThat(dao.delete("renamed"), is(false));
    session.getTransaction().commit();
    assertThat(dao.browse().stream().map(LdapServer::getName).toList(), contains("second"));
  }

  private static LdapServer server(final String name, final int order, final Secret secret) {
    LdapServer server = new LdapServer();
    server.setId(UUID.randomUUID().toString());
    server.setName(name);
    server.setOrder(order);
    server.setProtocol("ldaps");
    server.setHost("ldap.example.org");
    server.setPort(636);
    server.setUseTrustStore(true);
    server.setSearchBase("dc=example,dc=org");
    server.setAuthScheme("simple");
    server.setAuthUsername("cn=admin,dc=example,dc=org");
    server.setAuthPasswordSecret(secret);
    server.setConnectionTimeout(30);
    server.setConnectionRetryDelay(300);
    server.setMaxIncidentsCount(3);
    server.setUserBaseDn("ou=people");
    server.setUserObjectClass("inetOrgPerson");
    server.setUserIdAttribute("uid");
    server.setUserRealNameAttribute("cn");
    server.setUserEmailAddressAttribute("mail");
    server.setLdapGroupsAsRoles(true);
    server.setGroupType("static");
    server.setGroupBaseDn("ou=groups");
    server.setGroupObjectClass("groupOfUniqueNames");
    server.setGroupIdAttribute("cn");
    server.setGroupMemberAttribute("uniqueMember");
    server.setGroupMemberFormat("${dn}");
    return server;
  }
}
