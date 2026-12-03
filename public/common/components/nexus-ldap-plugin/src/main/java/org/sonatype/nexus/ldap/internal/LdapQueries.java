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

import java.util.ArrayList;
import java.util.Hashtable;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import javax.annotation.Nullable;
import javax.naming.AuthenticationException;
import javax.naming.Context;
import javax.naming.InvalidNameException;
import javax.naming.NamingEnumeration;
import javax.naming.NamingException;
import javax.naming.PartialResultException;
import javax.naming.SizeLimitExceededException;
import javax.naming.directory.Attribute;
import javax.naming.directory.Attributes;
import javax.naming.directory.DirContext;
import javax.naming.directory.SearchControls;
import javax.naming.directory.SearchResult;
import javax.naming.ldap.InitialLdapContext;
import javax.naming.ldap.LdapName;
import javax.naming.ldap.Rdn;
import javax.net.ssl.SSLSocketFactory;

import org.sonatype.nexus.ldap.internal.persist.LdapServer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static com.google.common.base.Strings.isNullOrEmpty;
import static java.util.Objects.requireNonNull;

/**
 * LDAP lookups against one server, over JNDI. Every value a user supplies (username, member value) is passed as a
 * JNDI filter argument, so it is escaped; attribute and object class names come from the administrator.
 */
class LdapQueries
{
  private static final Logger log = LoggerFactory.getLogger(LdapQueries.class);

  static final String PASSWORD_ATTRIBUTE_BINARY = "java.naming.ldap.attributes.binary";

  private final LdapServer server;

  @Nullable
  private final char[] systemPassword;

  private final Supplier<SSLSocketFactory> trustStoreSocketFactory;

  LdapQueries(
      final LdapServer server,
      @Nullable final char[] systemPassword,
      final Supplier<SSLSocketFactory> trustStoreSocketFactory)
  {
    this.server = requireNonNull(server);
    this.systemPassword = systemPassword;
    this.trustStoreSocketFactory = requireNonNull(trustStoreSocketFactory);
  }

  LdapServer server() {
    return server;
  }

  /**
   * A context bound with the configured system credentials (or anonymously).
   */
  DirContext systemContext() throws NamingException {
    String scheme = scheme();
    if ("none".equals(scheme)) {
      return connect("none", null, null);
    }
    if (systemPassword == null || systemPassword.length == 0) {
      throw new AuthenticationException("No system password configured for LDAP server " + server.getName());
    }
    return connect(scheme, server.getAuthUsername(), systemPassword);
  }

  Optional<LdapUser> findUser(final DirContext context, final String username) throws NamingException {
    List<LdapUser> users = searchUsers(context, "{0}", new Object[]{username}, 2);
    if (users.size() > 1) {
      log.warn("More than one LDAP entry on {} matches user id {}; refusing to pick one", server.getName(), username);
      return Optional.empty();
    }
    return users.stream().findFirst();
  }

  /**
   * Users whose id starts with {@code prefix} (all users when blank), at most {@code limit}.
   */
  List<LdapUser> searchUsers(final DirContext context, @Nullable final String prefix, final int limit)
      throws NamingException
  {
    if (isNullOrEmpty(prefix)) {
      return searchUsers(context, "*", new Object[0], limit);
    }
    return searchUsers(context, "{0}*", new Object[]{prefix}, limit);
  }

  private List<LdapUser> searchUsers(
      final DirContext context,
      final String idPattern,
      final Object[] arguments,
      final int limit) throws NamingException
  {
    String filter = "(&(objectClass=" + server.getUserObjectClass() + ")(" + server.getUserIdAttribute() + "="
        + idPattern + ")" + extraFilter() + ")";
    SearchControls controls = controls(server.isUserSubtree(), limit, userAttributes());
    List<LdapUser> users = new ArrayList<>();
    NamingEnumeration<SearchResult> results = context.search(name(server.getUserBaseDn()), filter, arguments, controls);
    try {
      while (hasMore(results)) {
        SearchResult result = results.next();
        LdapUser user = toUser(context, result);
        if (user != null) {
          users.add(user);
        }
      }
    }
    finally {
      results.close();
    }
    return users;
  }

  /**
   * Names of all groups that can be mapped to roles, at most {@code limit}.
   */
  Set<String> listGroups(final DirContext context, final int limit) throws NamingException {
    Set<String> groups = new LinkedHashSet<>();
    if (!server.isLdapGroupsAsRoles()) {
      return groups;
    }
    if (server.isDynamicGroups()) {
      String memberOf = server.getUserMemberOfAttribute();
      String filter = "(&(objectClass=" + server.getUserObjectClass() + ")(" + memberOf + "=*))";
      collect(context.search(name(server.getUserBaseDn()), filter, controls(server.isUserSubtree(), 0,
          new String[]{memberOf})), memberOf, true, groups, limit);
    }
    else {
      String filter = "(objectClass=" + server.getGroupObjectClass() + ")";
      collect(context.search(name(server.getGroupBaseDn()), filter, controls(server.isGroupSubtree(), limit,
          new String[]{server.getGroupIdAttribute()})), server.getGroupIdAttribute(), false, groups, limit);
    }
    return groups;
  }

  /**
   * Whether {@code group} is a group {@link #listGroups} would offer, without its limit.
   */
  boolean hasGroup(final DirContext context, final String group) throws NamingException {
    if (!server.isLdapGroupsAsRoles()) {
      return false;
    }
    if (server.isDynamicGroups()) {
      // memberOf holds group DNs, which a filter cannot match by their RDN value alone
      return listGroups(context, Integer.MAX_VALUE).contains(group);
    }
    String filter = "(&(objectClass=" + server.getGroupObjectClass() + ")(" + server.getGroupIdAttribute() + "={0}))";
    Set<String> found = new LinkedHashSet<>();
    collect(context.search(name(server.getGroupBaseDn()), filter, new Object[]{group},
        controls(server.isGroupSubtree(), 0, new String[]{server.getGroupIdAttribute()})),
        server.getGroupIdAttribute(), false, found, Integer.MAX_VALUE);
    // LDAP matches case-insensitively, but roles are mapped by the exact group name
    return found.contains(group);
  }

  /**
   * Whether {@code password} is the user's password: by binding as the user, or by comparing with the password
   * attribute when one is configured. An empty password never matches, since LDAP treats it as an anonymous bind.
   */
  boolean checkPassword(final DirContext context, final LdapUser user, final char[] password)
      throws NamingException
  {
    if (password == null || password.length == 0) {
      return false;
    }
    if (!isNullOrEmpty(server.getUserPasswordAttribute())) {
      Attribute stored = context.getAttributes(new LdapName(user.dn()), new String[]{server.getUserPasswordAttribute()})
          .get(server.getUserPasswordAttribute());
      if (stored == null) {
        return false;
      }
      NamingEnumeration<?> values = stored.getAll();
      while (values.hasMore()) {
        if (LdapPasswords.matches(values.next(), password)) {
          return true;
        }
      }
      return false;
    }
    String scheme = scheme();
    boolean sasl = scheme.contains("-");
    try {
      connect(sasl ? scheme : "simple", sasl ? user.username() : user.dn(), password).close();
      return true;
    }
    catch (AuthenticationException e) {
      log.debug("LDAP bind as {} on {} failed: {}", user.dn(), server.getName(), e.toString());
      return false;
    }
  }

  private DirContext connect(final String scheme, @Nullable final String principal, @Nullable final char[] password)
      throws NamingException
  {
    Hashtable<String, Object> env = new Hashtable<>();
    env.put(Context.INITIAL_CONTEXT_FACTORY, "com.sun.jndi.ldap.LdapCtxFactory");
    env.put(Context.PROVIDER_URL, protocol() + "://" + server.getHost() + ":" + server.getPort());
    // AD answers searches from the domain root with referrals to hosts we may not reach; results stay complete
    env.put(Context.REFERRAL, "ignore");
    String timeout = String.valueOf(Math.max(1, server.getConnectionTimeout()) * 1000L);
    env.put("com.sun.jndi.ldap.connect.timeout", timeout);
    env.put("com.sun.jndi.ldap.read.timeout", timeout);
    if ("ldaps".equals(protocol()) && server.isUseTrustStore()) {
      TrustStoreSocketFactory.setDelegate(trustStoreSocketFactory.get());
      env.put("java.naming.ldap.factory.socket", TrustStoreSocketFactory.class.getName());
    }
    if (!isNullOrEmpty(server.getUserPasswordAttribute())) {
      env.put(PASSWORD_ATTRIBUTE_BINARY, server.getUserPasswordAttribute());
    }
    env.put(Context.SECURITY_AUTHENTICATION, scheme);
    if (!"none".equals(scheme)) {
      env.put(Context.SECURITY_PRINCIPAL, principal == null ? "" : principal);
      env.put(Context.SECURITY_CREDENTIALS, password == null ? "" : new String(password));
      if (!isNullOrEmpty(server.getAuthRealm())) {
        env.put("java.naming.security.sasl.realm", server.getAuthRealm());
      }
    }
    return new InitialLdapContext(env, null);
  }

  @Nullable
  private LdapUser toUser(final DirContext context, final SearchResult result) throws NamingException {
    Attributes attributes = result.getAttributes();
    String username = firstValue(attributes, server.getUserIdAttribute());
    if (username == null) {
      return null;
    }
    String dn = result.getNameInNamespace();
    Set<String> membership = new LinkedHashSet<>();
    if (server.isLdapGroupsAsRoles()) {
      if (server.isDynamicGroups()) {
        Attribute memberOf = attributes.get(server.getUserMemberOfAttribute());
        if (memberOf != null) {
          NamingEnumeration<?> values = memberOf.getAll();
          while (values.hasMore()) {
            membership.add(groupName(String.valueOf(values.next())));
          }
        }
      }
      else {
        membership.addAll(staticGroups(context, username, dn));
      }
    }
    return new LdapUser(username, dn, firstValue(attributes, server.getUserRealNameAttribute()),
        firstValue(attributes, server.getUserEmailAddressAttribute()), membership, server.getName());
  }

  private Set<String> staticGroups(final DirContext context, final String username, final String dn)
      throws NamingException
  {
    String format = isNullOrEmpty(server.getGroupMemberFormat()) ? "${dn}" : server.getGroupMemberFormat();
    // a format with '=' is a DN template, so the username has to be a valid RDN value inside it
    String member = format
        .replace("${username}", format.contains("=") ? Rdn.escapeValue(username) : username)
        .replace("${dn}", dn);
    String filter = "(&(objectClass=" + server.getGroupObjectClass() + ")(" + server.getGroupMemberAttribute()
        + "={0}))";
    Set<String> groups = new LinkedHashSet<>();
    collect(context.search(name(server.getGroupBaseDn()), filter, new Object[]{member},
        controls(server.isGroupSubtree(), 0, new String[]{server.getGroupIdAttribute()})),
        server.getGroupIdAttribute(), false, groups, Integer.MAX_VALUE);
    return groups;
  }

  private static void collect(
      final NamingEnumeration<SearchResult> results,
      final String attribute,
      final boolean groupDns,
      final Set<String> into,
      final int limit) throws NamingException
  {
    try {
      while (into.size() < limit && hasMore(results)) {
        Attribute values = results.next().getAttributes().get(attribute);
        if (values != null) {
          NamingEnumeration<?> all = values.getAll();
          while (all.hasMore() && into.size() < limit) {
            String value = String.valueOf(all.next());
            into.add(groupDns ? groupName(value) : value);
          }
        }
      }
    }
    finally {
      results.close();
    }
  }

  private static boolean hasMore(final NamingEnumeration<SearchResult> results) throws NamingException {
    try {
      return results.hasMore();
    }
    catch (PartialResultException | SizeLimitExceededException e) {
      return false;
    }
  }

  /**
   * The value of the most specific RDN of a group DN, e.g. {@code developers} for
   * {@code cn=developers,ou=groups,dc=example,dc=org}.
   */
  static String groupName(final String groupDn) {
    try {
      LdapName name = new LdapName(groupDn);
      return name.isEmpty() ? groupDn : String.valueOf(name.getRdn(name.size() - 1).getValue());
    }
    catch (InvalidNameException e) {
      return groupDn;
    }
  }

  @Nullable
  private static String firstValue(final Attributes attributes, @Nullable final String name)
      throws NamingException
  {
    if (isNullOrEmpty(name)) {
      return null;
    }
    Attribute attribute = attributes.get(name);
    return attribute == null || attribute.size() == 0 ? null : String.valueOf(attribute.get());
  }

  private String[] userAttributes() {
    List<String> names = new ArrayList<>(List.of(server.getUserIdAttribute(), server.getUserRealNameAttribute(),
        server.getUserEmailAddressAttribute()));
    if (server.isLdapGroupsAsRoles() && server.isDynamicGroups()) {
      names.add(server.getUserMemberOfAttribute());
    }
    return names.stream().filter(name -> !isNullOrEmpty(name)).toArray(String[]::new);
  }

  private String extraFilter() {
    String filter = server.getUserLdapFilter();
    if (isNullOrEmpty(filter) || filter.isBlank()) {
      return "";
    }
    filter = filter.trim();
    return filter.startsWith("(") ? filter : "(" + filter + ")";
  }

  private static SearchControls controls(final boolean subtree, final int limit, final String[] attributes) {
    SearchControls controls = new SearchControls();
    controls.setSearchScope(subtree ? SearchControls.SUBTREE_SCOPE : SearchControls.ONELEVEL_SCOPE);
    controls.setReturningAttributes(attributes);
    if (limit > 0 && limit < Integer.MAX_VALUE) {
      controls.setCountLimit(limit);
    }
    return controls;
  }

  /**
   * {@link #dn} as a {@link LdapName}; JNDI would parse a plain string as a composite name, splitting on '/'.
   */
  private LdapName name(@Nullable final String relative) throws InvalidNameException {
    return new LdapName(dn(relative));
  }

  /**
   * {@code relative} under the server's search base.
   */
  String dn(@Nullable final String relative) {
    String base = server.getSearchBase() == null ? "" : server.getSearchBase().trim();
    String rel = relative == null ? "" : relative.trim();
    if (rel.isEmpty()) {
      return base;
    }
    return base.isEmpty() ? rel : rel + "," + base;
  }

  private String scheme() {
    return isNullOrEmpty(server.getAuthScheme()) ? "none" : server.getAuthScheme();
  }

  private String protocol() {
    return server.getProtocol().toLowerCase(Locale.ENGLISH);
  }
}
