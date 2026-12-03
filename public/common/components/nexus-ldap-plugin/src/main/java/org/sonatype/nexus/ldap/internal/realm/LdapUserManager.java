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

import java.util.Set;
import java.util.stream.Collectors;

import javax.naming.NamingException;

import org.sonatype.nexus.common.event.EventManager;
import org.sonatype.nexus.ldap.internal.LdapManager;
import org.sonatype.nexus.ldap.internal.LdapUser;
import org.sonatype.nexus.security.role.RoleIdentifier;
import org.sonatype.nexus.security.user.AbstractReadOnlyUserManager;
import org.sonatype.nexus.security.user.User;
import org.sonatype.nexus.security.user.UserNotFoundException;
import org.sonatype.nexus.security.user.UserNotFoundTransientException;
import org.sonatype.nexus.security.user.UserSearchCriteria;
import org.sonatype.nexus.security.user.UserStatus;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Exposes LDAP users (source {@value #SOURCE}) to the Users page and to role mapping. Read only: users and their
 * groups are managed in LDAP; Package Hub roles are assigned to LDAP users through role mappings.
 */
@Component
@Qualifier(LdapUserManager.SOURCE)
public class LdapUserManager
    extends AbstractReadOnlyUserManager
{
  public static final String SOURCE = "LDAP";

  private final LdapManager ldapManager;

  @Autowired
  public LdapUserManager(final EventManager eventManager, final LdapManager ldapManager) {
    super(eventManager);
    this.ldapManager = requireNonNull(ldapManager);
  }

  @Override
  public String getSource() {
    return SOURCE;
  }

  @Override
  public String getAuthenticationRealmName() {
    return LdapRealm.NAME;
  }

  @Override
  public boolean isConfigured() {
    return ldapManager.isConfigured();
  }

  @Override
  public Set<User> listUsers() {
    return toUsers(ldapManager.searchUsers(null, UserSearchCriteria.FALL_BACK_USER_LIMIT_TO_AVOID_OOM));
  }

  @Override
  public Set<String> listUserIds() {
    return listUsers().stream().map(User::getUserId).collect(Collectors.toSet());
  }

  @Override
  public Set<User> searchUsers(final UserSearchCriteria criteria) {
    int limit = criteria.getLimit() != null
        ? criteria.getLimit()
        : UserSearchCriteria.FALL_BACK_USER_LIMIT_TO_AVOID_OOM;
    return filterListInMemory(toUsers(ldapManager.searchUsers(criteria.getUserId(), limit)), criteria);
  }

  @Override
  public User getUser(final String userId) throws UserNotFoundException {
    try {
      return ldapManager.findUser(userId).map(this::toUser).orElseThrow(() -> new UserNotFoundException(userId));
    }
    catch (NamingException e) {
      // transient, so tokens and role mappings of the user survive an LDAP outage
      throw new UserNotFoundTransientException(userId, "LDAP is unavailable", e);
    }
  }

  @Override
  public User getUser(final String userId, final Set<String> roleIds) throws UserNotFoundException {
    return getUser(userId);
  }

  private Set<User> toUsers(final Set<LdapUser> users) {
    return users.stream().map(this::toUser).collect(Collectors.toCollection(java.util.LinkedHashSet::new));
  }

  private User toUser(final LdapUser ldapUser) {
    User user = new User();
    user.setUserId(ldapUser.username());
    user.setSource(SOURCE);
    user.setName(ldapUser.realName() != null ? ldapUser.realName() : ldapUser.username());
    user.setFirstName(user.getName());
    user.setLastName("");
    user.setEmailAddress(ldapUser.email());
    user.setStatus(UserStatus.active);
    user.setReadOnly(true);
    user.setRoles(ldapUser.membership().stream()
        .map(group -> new RoleIdentifier(SOURCE, group))
        .collect(Collectors.toSet()));
    return user;
  }
}
