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
package org.sonatype.nexus.oauth2.internal.persist;

import java.time.OffsetDateTime;
import java.util.List;

import org.sonatype.nexus.datastore.api.DataSession;
import org.sonatype.nexus.testdb.DataSessionRule;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.is;
import static org.sonatype.nexus.datastore.api.DataStoreManager.DEFAULT_DATASTORE_NAME;

public class OAuth2UserDAOTest
{
  @Rule
  public DataSessionRule sessionRule = new DataSessionRule().access(OAuth2UserDAO.class);

  private DataSession<?> session;

  private OAuth2UserDAO dao;

  @Before
  public void setUp() {
    session = sessionRule.openSession(DEFAULT_DATASTORE_NAME);
    dao = session.access(OAuth2UserDAO.class);
  }

  @After
  public void tearDown() {
    session.close();
  }

  @Test
  public void storesUpdatesSearchesAndListsGroups() {
    assertThat(dao.browse(10), empty());
    assertThat(dao.update(user("alice", "devs", "ops")), is(false));

    dao.create(user("alice", "devs", "ops"));
    dao.create(user("Bob", "devs"));
    dao.create(user("carol"));
    session.getTransaction().commit();

    assertThat(dao.browse(10).stream().map(OAuth2UserData::getUserId).toList(), containsInAnyOrder("Bob", "alice", "carol"));
    assertThat(dao.browse(1).size(), is(1));
    assertThat(dao.search("BO", 10).stream().map(OAuth2UserData::getUserId).toList(), contains("Bob"));
    assertThat(dao.search("nobody", 10), empty());

    OAuth2UserData alice = dao.read("alice").orElseThrow();
    assertThat(alice.getEmail(), is("alice@example.org"));
    assertThat(alice.getGroupSet(), contains("devs", "ops"));
    assertThat(dao.read("carol").orElseThrow().getGroupSet(), empty());

    assertThat(dao.update(user("alice", "admins")), is(true));
    session.getTransaction().commit();
    assertThat(dao.read("alice").orElseThrow().getGroupSet(), contains("admins"));
    assertThat(dao.browseGroups(), containsInAnyOrder("admins", "devs", ""));
  }

  private static OAuth2UserData user(final String userId, final String... groups) {
    OAuth2UserData user = new OAuth2UserData();
    user.setUserId(userId);
    user.setFirstName(userId);
    user.setLastName("Example");
    user.setEmail(userId.toLowerCase() + "@example.org");
    user.setGroupSet(List.of(groups));
    user.setLastLogin(OffsetDateTime.now());
    return user;
  }
}
