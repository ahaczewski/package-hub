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

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.sonatype.nexus.ldap.internal.LdapManager;
import org.sonatype.nexus.security.authz.AbstractReadOnlyAuthorizationManager;
import org.sonatype.nexus.security.privilege.NoSuchPrivilegeException;
import org.sonatype.nexus.security.privilege.Privilege;
import org.sonatype.nexus.security.role.NoSuchRoleException;
import org.sonatype.nexus.security.role.Role;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Offers LDAP groups as external roles, so an administrator can map a group to Package Hub privileges by creating
 * a role with the group's name.
 */
@Component
@Qualifier(LdapUserManager.SOURCE)
public class LdapAuthorizationManager
    extends AbstractReadOnlyAuthorizationManager
{
  private final LdapManager ldapManager;

  @Autowired
  public LdapAuthorizationManager(final LdapManager ldapManager) {
    this.ldapManager = requireNonNull(ldapManager);
  }

  @Override
  public String getSource() {
    return LdapUserManager.SOURCE;
  }

  @Override
  public Set<Role> listRoles() {
    return ldapManager.listGroups().stream().map(this::toRole).collect(Collectors.toSet());
  }

  @Override
  public Role getRole(final String roleId) {
    if (!ldapManager.hasGroup(roleId)) {
      throw new NoSuchRoleException(roleId);
    }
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
    return new Role(group, group, "LDAP group " + group, getSource(), true, Collections.emptySet(),
        Collections.emptySet());
  }
}
