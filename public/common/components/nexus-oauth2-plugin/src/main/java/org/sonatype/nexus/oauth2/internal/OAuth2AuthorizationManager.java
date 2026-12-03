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

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.sonatype.nexus.oauth2.internal.persist.OAuth2UserStore;
import org.sonatype.nexus.security.authz.AbstractReadOnlyAuthorizationManager;
import org.sonatype.nexus.security.privilege.NoSuchPrivilegeException;
import org.sonatype.nexus.security.privilege.Privilege;
import org.sonatype.nexus.security.role.Role;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Identity provider groups, offered for external role mapping. Groups cannot be listed from the provider, so the list
 * holds the groups of users who signed in, and any group name can be mapped before anyone of that group signs in.
 */
@Component
@Qualifier(OAuth2UserManager.SOURCE)
public class OAuth2AuthorizationManager
    extends AbstractReadOnlyAuthorizationManager
{
  private final OAuth2UserStore users;

  @Autowired
  public OAuth2AuthorizationManager(final OAuth2UserStore users) {
    this.users = requireNonNull(users);
  }

  @Override
  public String getSource() {
    return OAuth2UserManager.SOURCE;
  }

  @Override
  public Set<Role> listRoles() {
    return users.groups().stream().map(this::toRole).collect(Collectors.toSet());
  }

  @Override
  public Role getRole(final String roleId) {
    return toRole(roleId);
  }

  @Override
  public Set<Privilege> listPrivileges() {
    return Collections.emptySet();
  }

  @Override
  public Privilege getPrivilege(final String privilegeId) throws NoSuchPrivilegeException {
    throw new NoSuchPrivilegeException(privilegeId);
  }

  @Override
  public Privilege getPrivilegeByName(final String privilegeName) throws NoSuchPrivilegeException {
    throw new NoSuchPrivilegeException(privilegeName);
  }

  @Override
  public List<Privilege> getPrivileges(final Set<String> privilegeIds) {
    return Collections.emptyList();
  }

  private Role toRole(final String group) {
    return new Role(group, group, "OAuth 2.0 group " + group, getSource(), true, Collections.emptySet(),
        Collections.emptySet());
  }
}
