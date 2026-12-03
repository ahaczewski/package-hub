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

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.sonatype.nexus.common.event.EventManager;
import org.sonatype.nexus.oauth2.internal.persist.OAuth2UserData;
import org.sonatype.nexus.oauth2.internal.persist.OAuth2UserStore;
import org.sonatype.nexus.security.role.RoleIdentifier;
import org.sonatype.nexus.security.user.AbstractReadOnlyUserManager;
import org.sonatype.nexus.security.user.User;
import org.sonatype.nexus.security.user.UserNotFoundException;
import org.sonatype.nexus.security.user.UserSearchCriteria;
import org.sonatype.nexus.security.user.UserStatus;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * The users who have signed in through the identity provider, so roles can be assigned to them and their user tokens
 * keep working between sign-ins.
 */
@Component
@Qualifier(OAuth2UserManager.SOURCE)
public class OAuth2UserManager
    extends AbstractReadOnlyUserManager
{
  public static final String SOURCE = "OAuth2";

  private final OAuth2UserStore users;

  private final OAuth2ConfigurationManager configuration;

  @Autowired
  public OAuth2UserManager(
      final EventManager eventManager,
      final OAuth2UserStore users,
      final OAuth2ConfigurationManager configuration)
  {
    super(eventManager);
    this.users = requireNonNull(users);
    this.configuration = requireNonNull(configuration);
  }

  @Override
  public String getSource() {
    return SOURCE;
  }

  @Override
  public String getAuthenticationRealmName() {
    return OAuth2Realm.NAME;
  }

  @Override
  public boolean isConfigured() {
    return configuration.isConfigured();
  }

  @Override
  public Set<User> listUsers() {
    return toUsers(users.browse(UserSearchCriteria.FALL_BACK_USER_LIMIT_TO_AVOID_OOM));
  }

  @Override
  public Set<String> listUserIds() {
    return listUsers().stream().map(User::getUserId).collect(Collectors.toCollection(LinkedHashSet::new));
  }

  @Override
  public Set<User> searchUsers(final UserSearchCriteria criteria) {
    int limit = criteria.getLimit() != null ? criteria.getLimit() : UserSearchCriteria.FALL_BACK_USER_LIMIT_TO_AVOID_OOM;
    String userId = criteria.getUserId();
    List<OAuth2UserData> found = userId == null || userId.isEmpty() ? users.browse(limit) : users.search(userId, limit);
    return filterListInMemory(toUsers(found), criteria);
  }

  @Override
  public User getUser(final String userId) throws UserNotFoundException {
    return users.read(userId).map(this::toUser).orElseThrow(() -> new UserNotFoundException(userId));
  }

  @Override
  public User getUser(final String userId, final Set<String> roleIds) throws UserNotFoundException {
    return getUser(userId);
  }

  private Set<User> toUsers(final List<OAuth2UserData> found) {
    return found.stream().map(this::toUser).collect(Collectors.toCollection(LinkedHashSet::new));
  }

  private User toUser(final OAuth2UserData data) {
    User user = new User();
    user.setUserId(data.getUserId());
    user.setSource(SOURCE);
    user.setFirstName(data.getFirstName() != null ? data.getFirstName() : data.getUserId());
    user.setLastName(data.getLastName() != null ? data.getLastName() : "");
    user.setName((user.getFirstName() + " " + user.getLastName()).trim());
    user.setEmailAddress(data.getEmail());
    user.setStatus(UserStatus.active);
    user.setReadOnly(true);
    user.setRoles(data.getGroupSet().stream()
        .map(group -> new RoleIdentifier(SOURCE, group))
        .collect(Collectors.toSet()));
    return user;
  }
}
