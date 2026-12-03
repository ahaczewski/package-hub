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

import java.util.List;

/**
 * Typical user and group mappings an administrator can start from. Fields match the UI template models.
 */
public class LdapSchemaTemplate
{
  public static final List<LdapSchemaTemplate> TEMPLATES = List.of(
      new LdapSchemaTemplate("Active Directory", "cn=users", true, "user", "", "sAMAccountName", "cn", "mail",
          "dynamic", null, false, null, null, null, null, "memberOf"),
      new LdapSchemaTemplate("Generic Ldap Server", "ou=people", false, "inetOrgPerson", "", "uid", "cn", "mail",
          "static", "ou=groups", false, "groupOfUniqueNames", "cn", "uniqueMember", "${dn}", null),
      new LdapSchemaTemplate("Posix with Dynamic Groups", "ou=people", false, "inetOrgPerson", "", "uid", "cn",
          "mail", "dynamic", null, false, null, null, null, null, "memberOf"),
      new LdapSchemaTemplate("Posix with Static Groups", "ou=people", false, "posixAccount", "", "uid", "cn", "mail",
          "static", "ou=groups", false, "posixGroup", "cn", "memberUid", "${username}", null));

  private final String name;

  private final String userBaseDn;

  private final boolean userSubtree;

  private final String userObjectClass;

  private final String userLdapFilter;

  private final String userIdAttribute;

  private final String userRealNameAttribute;

  private final String userEmailAddressAttribute;

  private final String userPasswordAttribute = "";

  private final boolean ldapGroupsAsRoles = true;

  private final String groupType;

  private final String groupBaseDn;

  private final boolean groupSubtree;

  private final String groupObjectClass;

  private final String groupIdAttribute;

  private final String groupMemberAttribute;

  private final String groupMemberFormat;

  private final String userMemberOfAttribute;

  @SuppressWarnings("java:S107") // one argument per template field keeps the table above readable
  private LdapSchemaTemplate(
      final String name,
      final String userBaseDn,
      final boolean userSubtree,
      final String userObjectClass,
      final String userLdapFilter,
      final String userIdAttribute,
      final String userRealNameAttribute,
      final String userEmailAddressAttribute,
      final String groupType,
      final String groupBaseDn,
      final boolean groupSubtree,
      final String groupObjectClass,
      final String groupIdAttribute,
      final String groupMemberAttribute,
      final String groupMemberFormat,
      final String userMemberOfAttribute)
  {
    this.name = name;
    this.userBaseDn = userBaseDn;
    this.userSubtree = userSubtree;
    this.userObjectClass = userObjectClass;
    this.userLdapFilter = userLdapFilter;
    this.userIdAttribute = userIdAttribute;
    this.userRealNameAttribute = userRealNameAttribute;
    this.userEmailAddressAttribute = userEmailAddressAttribute;
    this.groupType = groupType;
    this.groupBaseDn = groupBaseDn;
    this.groupSubtree = groupSubtree;
    this.groupObjectClass = groupObjectClass;
    this.groupIdAttribute = groupIdAttribute;
    this.groupMemberAttribute = groupMemberAttribute;
    this.groupMemberFormat = groupMemberFormat;
    this.userMemberOfAttribute = userMemberOfAttribute;
  }

  public String getName() {
    return name;
  }

  public String getUserBaseDn() {
    return userBaseDn;
  }

  public boolean isUserSubtree() {
    return userSubtree;
  }

  public String getUserObjectClass() {
    return userObjectClass;
  }

  public String getUserLdapFilter() {
    return userLdapFilter;
  }

  public String getUserIdAttribute() {
    return userIdAttribute;
  }

  public String getUserRealNameAttribute() {
    return userRealNameAttribute;
  }

  public String getUserEmailAddressAttribute() {
    return userEmailAddressAttribute;
  }

  public String getUserPasswordAttribute() {
    return userPasswordAttribute;
  }

  public boolean isLdapGroupsAsRoles() {
    return ldapGroupsAsRoles;
  }

  public String getGroupType() {
    return groupType;
  }

  public String getGroupBaseDn() {
    return groupBaseDn;
  }

  public boolean isGroupSubtree() {
    return groupSubtree;
  }

  public String getGroupObjectClass() {
    return groupObjectClass;
  }

  public String getGroupIdAttribute() {
    return groupIdAttribute;
  }

  public String getGroupMemberAttribute() {
    return groupMemberAttribute;
  }

  public String getGroupMemberFormat() {
    return groupMemberFormat;
  }

  public String getUserMemberOfAttribute() {
    return userMemberOfAttribute;
  }
}
