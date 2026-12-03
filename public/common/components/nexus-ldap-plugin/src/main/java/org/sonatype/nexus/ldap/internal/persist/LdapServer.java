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

import org.sonatype.nexus.crypto.secrets.Secret;

/**
 * One LDAP server: connection settings plus the user and group mapping. Field names match the Classic UI model, so
 * this class is also the Ext.Direct transfer object.
 * <p>
 * {@link #authPassword} carries a new system password in, and is never sent out; the stored password is
 * {@link #authPasswordSecret}.
 */
public class LdapServer
{
  public static final String GROUP_TYPE_STATIC = "static";

  public static final String GROUP_TYPE_DYNAMIC = "dynamic";

  private String id;

  private String name;

  private int order;

  private String url;

  private String protocol;

  private String host;

  private int port;

  private boolean useTrustStore;

  private String searchBase;

  private String authScheme;

  private String authRealm;

  private String authUsername;

  private String authPassword;

  // transient keeps it out of Ext.Direct (Gson) responses
  private transient Secret authPasswordSecret;

  private int connectionTimeout;

  private int connectionRetryDelay;

  private int maxIncidentsCount;

  private String userBaseDn;

  private boolean userSubtree;

  private String userObjectClass;

  private String userLdapFilter;

  private String userIdAttribute;

  private String userRealNameAttribute;

  private String userEmailAddressAttribute;

  private String userPasswordAttribute;

  private boolean ldapGroupsAsRoles;

  private String groupType;

  private String groupBaseDn;

  private boolean groupSubtree;

  private String groupObjectClass;

  private String groupIdAttribute;

  private String groupMemberAttribute;

  private String groupMemberFormat;

  private String userMemberOfAttribute;

  public LdapServer copy() {
    LdapServer copy = new LdapServer();
    copy.id = id;
    copy.name = name;
    copy.order = order;
    copy.url = url;
    copy.protocol = protocol;
    copy.host = host;
    copy.port = port;
    copy.useTrustStore = useTrustStore;
    copy.searchBase = searchBase;
    copy.authScheme = authScheme;
    copy.authRealm = authRealm;
    copy.authUsername = authUsername;
    copy.authPassword = authPassword;
    copy.authPasswordSecret = authPasswordSecret;
    copy.connectionTimeout = connectionTimeout;
    copy.connectionRetryDelay = connectionRetryDelay;
    copy.maxIncidentsCount = maxIncidentsCount;
    copy.userBaseDn = userBaseDn;
    copy.userSubtree = userSubtree;
    copy.userObjectClass = userObjectClass;
    copy.userLdapFilter = userLdapFilter;
    copy.userIdAttribute = userIdAttribute;
    copy.userRealNameAttribute = userRealNameAttribute;
    copy.userEmailAddressAttribute = userEmailAddressAttribute;
    copy.userPasswordAttribute = userPasswordAttribute;
    copy.ldapGroupsAsRoles = ldapGroupsAsRoles;
    copy.groupType = groupType;
    copy.groupBaseDn = groupBaseDn;
    copy.groupSubtree = groupSubtree;
    copy.groupObjectClass = groupObjectClass;
    copy.groupIdAttribute = groupIdAttribute;
    copy.groupMemberAttribute = groupMemberAttribute;
    copy.groupMemberFormat = groupMemberFormat;
    copy.userMemberOfAttribute = userMemberOfAttribute;
    return copy;
  }

  /**
   * A copy that is safe to hand to a client: no password of any kind, and the display URL filled in.
   */
  public LdapServer forDisplay() {
    LdapServer copy = copy();
    copy.authPassword = null;
    copy.authPasswordSecret = null;
    copy.url = protocol + "://" + host + ":" + port + "/" + (searchBase == null ? "" : searchBase);
    return copy;
  }

  public boolean isDynamicGroups() {
    return GROUP_TYPE_DYNAMIC.equalsIgnoreCase(groupType);
  }

  public String getId() {
    return id;
  }

  public void setId(final String id) {
    this.id = id;
  }

  public String getName() {
    return name;
  }

  public void setName(final String name) {
    this.name = name;
  }

  public int getOrder() {
    return order;
  }

  public void setOrder(final int order) {
    this.order = order;
  }

  public String getUrl() {
    return url;
  }

  public String getProtocol() {
    return protocol;
  }

  public void setProtocol(final String protocol) {
    this.protocol = protocol;
  }

  public String getHost() {
    return host;
  }

  public void setHost(final String host) {
    this.host = host;
  }

  public int getPort() {
    return port;
  }

  public void setPort(final int port) {
    this.port = port;
  }

  public boolean isUseTrustStore() {
    return useTrustStore;
  }

  public void setUseTrustStore(final boolean useTrustStore) {
    this.useTrustStore = useTrustStore;
  }

  public String getSearchBase() {
    return searchBase;
  }

  public void setSearchBase(final String searchBase) {
    this.searchBase = searchBase;
  }

  public String getAuthScheme() {
    return authScheme;
  }

  public void setAuthScheme(final String authScheme) {
    this.authScheme = authScheme;
  }

  public String getAuthRealm() {
    return authRealm;
  }

  public void setAuthRealm(final String authRealm) {
    this.authRealm = authRealm;
  }

  public String getAuthUsername() {
    return authUsername;
  }

  public void setAuthUsername(final String authUsername) {
    this.authUsername = authUsername;
  }

  public String getAuthPassword() {
    return authPassword;
  }

  public void setAuthPassword(final String authPassword) {
    this.authPassword = authPassword;
  }

  public Secret getAuthPasswordSecret() {
    return authPasswordSecret;
  }

  public void setAuthPasswordSecret(final Secret authPasswordSecret) {
    this.authPasswordSecret = authPasswordSecret;
  }

  public int getConnectionTimeout() {
    return connectionTimeout;
  }

  public void setConnectionTimeout(final int connectionTimeout) {
    this.connectionTimeout = connectionTimeout;
  }

  public int getConnectionRetryDelay() {
    return connectionRetryDelay;
  }

  public void setConnectionRetryDelay(final int connectionRetryDelay) {
    this.connectionRetryDelay = connectionRetryDelay;
  }

  public int getMaxIncidentsCount() {
    return maxIncidentsCount;
  }

  public void setMaxIncidentsCount(final int maxIncidentsCount) {
    this.maxIncidentsCount = maxIncidentsCount;
  }

  public String getUserBaseDn() {
    return userBaseDn;
  }

  public void setUserBaseDn(final String userBaseDn) {
    this.userBaseDn = userBaseDn;
  }

  public boolean isUserSubtree() {
    return userSubtree;
  }

  public void setUserSubtree(final boolean userSubtree) {
    this.userSubtree = userSubtree;
  }

  public String getUserObjectClass() {
    return userObjectClass;
  }

  public void setUserObjectClass(final String userObjectClass) {
    this.userObjectClass = userObjectClass;
  }

  public String getUserLdapFilter() {
    return userLdapFilter;
  }

  public void setUserLdapFilter(final String userLdapFilter) {
    this.userLdapFilter = userLdapFilter;
  }

  public String getUserIdAttribute() {
    return userIdAttribute;
  }

  public void setUserIdAttribute(final String userIdAttribute) {
    this.userIdAttribute = userIdAttribute;
  }

  public String getUserRealNameAttribute() {
    return userRealNameAttribute;
  }

  public void setUserRealNameAttribute(final String userRealNameAttribute) {
    this.userRealNameAttribute = userRealNameAttribute;
  }

  public String getUserEmailAddressAttribute() {
    return userEmailAddressAttribute;
  }

  public void setUserEmailAddressAttribute(final String userEmailAddressAttribute) {
    this.userEmailAddressAttribute = userEmailAddressAttribute;
  }

  public String getUserPasswordAttribute() {
    return userPasswordAttribute;
  }

  public void setUserPasswordAttribute(final String userPasswordAttribute) {
    this.userPasswordAttribute = userPasswordAttribute;
  }

  public boolean isLdapGroupsAsRoles() {
    return ldapGroupsAsRoles;
  }

  public void setLdapGroupsAsRoles(final boolean ldapGroupsAsRoles) {
    this.ldapGroupsAsRoles = ldapGroupsAsRoles;
  }

  public String getGroupType() {
    return groupType;
  }

  public void setGroupType(final String groupType) {
    this.groupType = groupType;
  }

  public String getGroupBaseDn() {
    return groupBaseDn;
  }

  public void setGroupBaseDn(final String groupBaseDn) {
    this.groupBaseDn = groupBaseDn;
  }

  public boolean isGroupSubtree() {
    return groupSubtree;
  }

  public void setGroupSubtree(final boolean groupSubtree) {
    this.groupSubtree = groupSubtree;
  }

  public String getGroupObjectClass() {
    return groupObjectClass;
  }

  public void setGroupObjectClass(final String groupObjectClass) {
    this.groupObjectClass = groupObjectClass;
  }

  public String getGroupIdAttribute() {
    return groupIdAttribute;
  }

  public void setGroupIdAttribute(final String groupIdAttribute) {
    this.groupIdAttribute = groupIdAttribute;
  }

  public String getGroupMemberAttribute() {
    return groupMemberAttribute;
  }

  public void setGroupMemberAttribute(final String groupMemberAttribute) {
    this.groupMemberAttribute = groupMemberAttribute;
  }

  public String getGroupMemberFormat() {
    return groupMemberFormat;
  }

  public void setGroupMemberFormat(final String groupMemberFormat) {
    this.groupMemberFormat = groupMemberFormat;
  }

  public String getUserMemberOfAttribute() {
    return userMemberOfAttribute;
  }

  public void setUserMemberOfAttribute(final String userMemberOfAttribute) {
    this.userMemberOfAttribute = userMemberOfAttribute;
  }

  @Override
  public String toString() {
    return "LdapServer{name=" + name + ", url=" + protocol + "://" + host + ":" + port + "/" + searchBase + "}";
  }
}
