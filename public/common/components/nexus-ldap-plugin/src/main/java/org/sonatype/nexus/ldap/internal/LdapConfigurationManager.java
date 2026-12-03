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
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nullable;

import org.sonatype.nexus.crypto.secrets.Secret;
import org.sonatype.nexus.crypto.secrets.SecretsService;
import org.sonatype.nexus.ldap.internal.persist.LdapServer;
import org.sonatype.nexus.ldap.internal.persist.LdapServerStore;
import org.sonatype.nexus.rest.ValidationErrorsException;
import org.sonatype.nexus.security.UserIdHelper;

import org.apache.shiro.SecurityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static com.google.common.base.Strings.isNullOrEmpty;
import static java.util.Objects.requireNonNull;

/**
 * Validates and stores LDAP server definitions. The system password is kept as a secret, and every change clears the
 * LDAP caches.
 */
@Component
public class LdapConfigurationManager
{
  static final String SECRET_PURPOSE = "ldap";

  private static final Set<String> SCHEMES = Set.of("none", "simple", "DIGEST-MD5", "CRAM-MD5");

  // path segments of the REST API next to /{name}
  private static final Set<String> RESERVED_NAMES =
      Set.of("cache", "templates", "change-order", "verify-connection", "verify-user-mapping", "verify-login");

  private static final Logger log = LoggerFactory.getLogger(LdapConfigurationManager.class);

  private final LdapServerStore store;

  private final SecretsService secretsService;

  private final LdapManager ldapManager;

  @Autowired
  public LdapConfigurationManager(
      final LdapServerStore store,
      final SecretsService secretsService,
      final LdapManager ldapManager)
  {
    this.store = requireNonNull(store);
    this.secretsService = requireNonNull(secretsService);
    this.ldapManager = requireNonNull(ldapManager);
  }

  public List<LdapServer> list() {
    return ldapManager.servers();
  }

  public Optional<LdapServer> get(final String name) {
    return list().stream().filter(server -> server.getName().equals(name)).findFirst();
  }

  public synchronized LdapServer create(final LdapServer server) {
    validate(server, null);
    if (get(server.getName()).isPresent()) {
      throw new ValidationErrorsException("name", "An LDAP server named " + server.getName() + " already exists");
    }
    LdapServer toStore = server.copy();
    toStore.setId(UUID.randomUUID().toString());
    toStore.setOrder(list().stream().mapToInt(LdapServer::getOrder).max().orElse(-1) + 1);
    toStore.setAuthPasswordSecret("none".equals(server.getAuthScheme()) ? null : encrypt(server.getAuthPassword()));
    toStore.setAuthPassword(null);
    try {
      store.create(toStore);
    }
    catch (RuntimeException e) {
      remove(toStore.getAuthPasswordSecret());
      throw e;
    }
    ldapManager.clearCache();
    return toStore;
  }

  /**
   * Replaces the server named {@code name}; a blank {@code authPassword} keeps the stored password.
   */
  public synchronized LdapServer update(final String name, final LdapServer server) {
    LdapServer existing = get(name).orElseThrow(() -> new LdapServerNotFoundException(name));
    validate(server, existing);
    if (!name.equals(server.getName()) && get(server.getName()).isPresent()) {
      throw new ValidationErrorsException("name", "An LDAP server named " + server.getName() + " already exists");
    }
    LdapServer toStore = server.copy();
    toStore.setId(existing.getId());
    toStore.setOrder(existing.getOrder());
    boolean newPassword = !isNullOrEmpty(server.getAuthPassword()) && !"none".equals(server.getAuthScheme());
    toStore.setAuthPasswordSecret(newPassword ? encrypt(server.getAuthPassword())
        : "none".equals(server.getAuthScheme()) ? null : existing.getAuthPasswordSecret());
    toStore.setAuthPassword(null);
    try {
      store.update(toStore);
    }
    catch (RuntimeException e) {
      if (newPassword) {
        remove(toStore.getAuthPasswordSecret());
      }
      throw e;
    }
    ldapManager.clearCache();
    if (toStore.getAuthPasswordSecret() != existing.getAuthPasswordSecret()) {
      remove(existing.getAuthPasswordSecret());
    }
    return toStore;
  }

  public synchronized void delete(final String name) {
    LdapServer existing = get(name).orElseThrow(() -> new LdapServerNotFoundException(name));
    store.delete(name);
    ldapManager.clearCache();
    remove(existing.getAuthPasswordSecret());
  }

  /**
   * Makes {@code names}, which must name every server exactly once, the authentication order.
   */
  public synchronized void changeOrder(final List<String> names) {
    Set<String> existing = new HashSet<>();
    list().forEach(server -> existing.add(server.getName()));
    if (names == null || names.size() != existing.size() || !existing.equals(new HashSet<>(names))) {
      throw new ValidationErrorsException("The new order has to list every LDAP server exactly once");
    }
    store.reorder(new ArrayList<>(names));
    ldapManager.clearCache();
  }

  /**
   * The system password to use for verifying {@code server}: the one it carries, otherwise the one stored for
   * {@code existingName}, which needs {@code nexus:ldap:update}. The stored password is only sent to the host, port
   * and account it is stored for, so verifying cannot leak it to another server.
   */
  @Nullable
  public char[] systemPassword(final LdapServer server, @Nullable final String existingName) {
    if (!isNullOrEmpty(server.getAuthPassword())) {
      return server.getAuthPassword().toCharArray();
    }
    if (existingName == null) {
      return null;
    }
    // the stored account can read the whole directory, which reading the configuration alone must not allow
    SecurityUtils.getSubject().checkPermission("nexus:ldap:update");
    return get(existingName)
        .filter(stored -> stored.getProtocol().equalsIgnoreCase(String.valueOf(server.getProtocol()))
            && stored.getHost().equalsIgnoreCase(String.valueOf(server.getHost()))
            && stored.getPort() == server.getPort()
            && Objects.equals(stored.getAuthUsername(), server.getAuthUsername()))
        .map(LdapServer::getAuthPasswordSecret)
        .map(Secret::decrypt)
        .orElse(null);
  }

  /**
   * Checks and normalises a server definition; {@code existing} is the stored definition it replaces, if any.
   */
  public void validate(final LdapServer server, @Nullable final LdapServer existing) {
    ValidationErrorsException errors = new ValidationErrorsException();
    required(errors, "name", server.getName());
    if (server.getName() != null && (server.getName().contains("/") || RESERVED_NAMES.contains(server.getName()))) {
      errors.withError("name", "The name cannot contain '/' or be one of " + RESERVED_NAMES);
    }
    required(errors, "host", server.getHost());
    required(errors, "searchBase", server.getSearchBase());
    required(errors, "userObjectClass", server.getUserObjectClass());
    required(errors, "userIdAttribute", server.getUserIdAttribute());
    required(errors, "userRealNameAttribute", server.getUserRealNameAttribute());
    required(errors, "userEmailAddressAttribute", server.getUserEmailAddressAttribute());

    String protocol = server.getProtocol() == null ? "" : server.getProtocol().toLowerCase(Locale.ENGLISH);
    if (!protocol.equals("ldap") && !protocol.equals("ldaps")) {
      errors.withError("protocol", "Protocol has to be ldap or ldaps");
    }
    server.setProtocol(protocol);
    if (server.getPort() < 1 || server.getPort() > 65535) {
      errors.withError("port", "Port has to be between 1 and 65535");
    }

    String scheme = normaliseScheme(server.getAuthScheme());
    if (!SCHEMES.contains(scheme)) {
      errors.withError("authScheme", "Authentication method has to be one of " + SCHEMES);
    }
    server.setAuthScheme(scheme);
    if (!"none".equals(scheme)) {
      required(errors, "authUsername", server.getAuthUsername());
      // the stored password must not follow the configuration to another server or account
      boolean hasStoredPassword = existing != null && existing.getAuthPasswordSecret() != null
          && existing.getProtocol().equalsIgnoreCase(protocol)
          && existing.getHost().equalsIgnoreCase(String.valueOf(server.getHost()))
          && existing.getPort() == server.getPort()
          && Objects.equals(existing.getAuthUsername(), server.getAuthUsername());
      if (isNullOrEmpty(server.getAuthPassword()) && !hasStoredPassword) {
        errors.withError("authPassword", "A password is required for authentication method " + scheme);
      }
    }

    if (server.getConnectionTimeout() <= 0) {
      server.setConnectionTimeout(30);
    }
    if (server.getConnectionRetryDelay() < 0) {
      errors.withError("connectionRetryDelay", "Retry delay cannot be negative");
    }
    if (server.getMaxIncidentsCount() < 0) {
      errors.withError("maxIncidentsCount", "Maximum incidents cannot be negative");
    }

    if (server.isLdapGroupsAsRoles()) {
      String groupType = server.getGroupType() == null ? "" : server.getGroupType().toLowerCase(Locale.ENGLISH);
      server.setGroupType(groupType);
      if (LdapServer.GROUP_TYPE_DYNAMIC.equals(groupType)) {
        required(errors, "userMemberOfAttribute", server.getUserMemberOfAttribute());
      }
      else if (LdapServer.GROUP_TYPE_STATIC.equals(groupType)) {
        required(errors, "groupObjectClass", server.getGroupObjectClass());
        required(errors, "groupIdAttribute", server.getGroupIdAttribute());
        required(errors, "groupMemberAttribute", server.getGroupMemberAttribute());
        required(errors, "groupMemberFormat", server.getGroupMemberFormat());
      }
      else {
        errors.withError("groupType", "Group type has to be static or dynamic");
      }
    }
    else {
      server.setGroupType(null);
    }

    if (errors.hasValidationErrors()) {
      throw errors;
    }
  }

  /**
   * Accepts both the JNDI names the Classic UI uses ({@code DIGEST-MD5}) and the REST enum names
   * ({@code DIGEST_MD5}), in any case.
   */
  static String normaliseScheme(@Nullable final String scheme) {
    if (isNullOrEmpty(scheme)) {
      return "none";
    }
    String upper = scheme.toUpperCase(Locale.ENGLISH).replace('_', '-');
    return upper.contains("-") ? upper : upper.toLowerCase(Locale.ENGLISH);
  }

  private static void required(
      final ValidationErrorsException errors,
      final String field,
      @Nullable final String value)
  {
    if (value == null || value.isBlank()) {
      errors.withError(field, "A value is required");
    }
  }

  @Nullable
  private Secret encrypt(@Nullable final String password) {
    if (isNullOrEmpty(password)) {
      return null;
    }
    return secretsService.encrypt(SECRET_PURPOSE, password.toCharArray(), UserIdHelper.get());
  }

  /**
   * Best effort: the configuration no longer refers to the secret, so a failure only leaves an orphaned secret.
   */
  private void remove(@Nullable final Secret secret) {
    if (secret != null) {
      try {
        secretsService.remove(secret);
      }
      catch (RuntimeException e) {
        log.warn("Failed to remove an unused LDAP password secret", e);
      }
    }
  }
}
