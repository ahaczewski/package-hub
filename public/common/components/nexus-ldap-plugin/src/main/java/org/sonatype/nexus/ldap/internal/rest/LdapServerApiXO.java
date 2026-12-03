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
package org.sonatype.nexus.ldap.internal.rest;

import java.util.Locale;

import org.sonatype.nexus.ldap.internal.persist.LdapServer;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import static com.fasterxml.jackson.annotation.JsonProperty.Access.WRITE_ONLY;

/**
 * LDAP server as the REST API reads and writes it ({@code /v1/security/ldap}). {@code authPassword} is accepted but
 * never returned; {@code authScheme} and {@code groupType} are enum names ({@code SIMPLE}, {@code DIGEST_MD5},
 * {@code STATIC}, ...).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class LdapServerApiXO
{
  public String id;

  public Integer order;

  public String name;

  public String protocol;

  public boolean useTrustStore;

  public String host;

  public Integer port;

  public String searchBase;

  public String authScheme;

  public String authRealm;

  public String authUsername;

  @JsonProperty(access = WRITE_ONLY)
  public String authPassword;

  public Integer connectionTimeoutSeconds;

  public Integer connectionRetryDelaySeconds;

  public Integer maxIncidentsCount;

  public String userBaseDn;

  public boolean userSubtree;

  public String userObjectClass;

  public String userLdapFilter;

  public String userIdAttribute;

  public String userRealNameAttribute;

  public String userEmailAddressAttribute;

  public String userPasswordAttribute;

  public boolean ldapGroupsAsRoles;

  public String groupType;

  public String groupBaseDn;

  public boolean groupSubtree;

  public String groupObjectClass;

  public String groupIdAttribute;

  public String groupMemberAttribute;

  public String groupMemberFormat;

  public String userMemberOfAttribute;

  static LdapServerApiXO from(final LdapServer server) {
    LdapServerApiXO xo = new LdapServerApiXO();
    xo.id = server.getId();
    xo.order = server.getOrder();
    xo.name = server.getName();
    xo.protocol = server.getProtocol();
    xo.useTrustStore = server.isUseTrustStore();
    xo.host = server.getHost();
    xo.port = server.getPort();
    xo.searchBase = server.getSearchBase();
    xo.authScheme = server.getAuthScheme() == null ? null
        : server.getAuthScheme().toUpperCase(Locale.ENGLISH).replace('-', '_');
    xo.authRealm = server.getAuthRealm();
    xo.authUsername = server.getAuthUsername();
    xo.connectionTimeoutSeconds = server.getConnectionTimeout();
    xo.connectionRetryDelaySeconds = server.getConnectionRetryDelay();
    xo.maxIncidentsCount = server.getMaxIncidentsCount();
    xo.userBaseDn = server.getUserBaseDn();
    xo.userSubtree = server.isUserSubtree();
    xo.userObjectClass = server.getUserObjectClass();
    xo.userLdapFilter = server.getUserLdapFilter();
    xo.userIdAttribute = server.getUserIdAttribute();
    xo.userRealNameAttribute = server.getUserRealNameAttribute();
    xo.userEmailAddressAttribute = server.getUserEmailAddressAttribute();
    xo.userPasswordAttribute = server.getUserPasswordAttribute();
    xo.ldapGroupsAsRoles = server.isLdapGroupsAsRoles();
    xo.groupType = server.getGroupType() == null ? null : server.getGroupType().toUpperCase(Locale.ENGLISH);
    xo.groupBaseDn = server.getGroupBaseDn();
    xo.groupSubtree = server.isGroupSubtree();
    xo.groupObjectClass = server.getGroupObjectClass();
    xo.groupIdAttribute = server.getGroupIdAttribute();
    xo.groupMemberAttribute = server.getGroupMemberAttribute();
    xo.groupMemberFormat = server.getGroupMemberFormat();
    xo.userMemberOfAttribute = server.getUserMemberOfAttribute();
    return xo;
  }

  LdapServer toLdapServer() {
    LdapServer server = new LdapServer();
    server.setId(id);
    server.setName(name);
    server.setProtocol(protocol);
    server.setUseTrustStore(useTrustStore);
    server.setHost(host);
    server.setPort(port == null ? 0 : port);
    server.setSearchBase(searchBase);
    server.setAuthScheme(authScheme);
    server.setAuthRealm(authRealm);
    server.setAuthUsername(authUsername);
    server.setAuthPassword(authPassword);
    server.setConnectionTimeout(connectionTimeoutSeconds == null ? 30 : connectionTimeoutSeconds);
    server.setConnectionRetryDelay(connectionRetryDelaySeconds == null ? 300 : connectionRetryDelaySeconds);
    server.setMaxIncidentsCount(maxIncidentsCount == null ? 3 : maxIncidentsCount);
    server.setUserBaseDn(userBaseDn);
    server.setUserSubtree(userSubtree);
    server.setUserObjectClass(userObjectClass);
    server.setUserLdapFilter(userLdapFilter);
    server.setUserIdAttribute(userIdAttribute);
    server.setUserRealNameAttribute(userRealNameAttribute);
    server.setUserEmailAddressAttribute(userEmailAddressAttribute);
    server.setUserPasswordAttribute(userPasswordAttribute);
    server.setLdapGroupsAsRoles(ldapGroupsAsRoles);
    server.setGroupType(groupType);
    server.setGroupBaseDn(groupBaseDn);
    server.setGroupSubtree(groupSubtree);
    server.setGroupObjectClass(groupObjectClass);
    server.setGroupIdAttribute(groupIdAttribute);
    server.setGroupMemberAttribute(groupMemberAttribute);
    server.setGroupMemberFormat(groupMemberFormat);
    server.setUserMemberOfAttribute(userMemberOfAttribute);
    return server;
  }
}
