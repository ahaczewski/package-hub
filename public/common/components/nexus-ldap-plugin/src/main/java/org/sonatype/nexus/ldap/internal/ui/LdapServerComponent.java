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
package org.sonatype.nexus.ldap.internal.ui;

import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import javax.naming.NamingException;

import org.sonatype.nexus.extdirect.DirectComponentSupport;
import org.sonatype.nexus.ldap.internal.LdapConfigurationManager;
import org.sonatype.nexus.ldap.internal.LdapErrors;
import org.sonatype.nexus.ldap.internal.LdapManager;
import org.sonatype.nexus.ldap.internal.LdapSchemaTemplate;
import org.sonatype.nexus.ldap.internal.LdapUser;
import org.sonatype.nexus.ldap.internal.persist.LdapServer;
import org.sonatype.nexus.rest.ValidationErrorsException;

import com.codahale.metrics.annotation.ExceptionMetered;
import com.codahale.metrics.annotation.Timed;
import com.softwarementors.extjs.djn.config.annotations.DirectAction;
import com.softwarementors.extjs.djn.config.annotations.DirectMethod;
import org.apache.shiro.authz.annotation.RequiresAuthentication;
import org.apache.shiro.authz.annotation.Logical;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Objects.requireNonNull;

/**
 * LDAP server administration for the Classic UI ({@code NX.direct.ldap_LdapServer}).
 */
@Component
@DirectAction(action = "ldap_LdapServer")
public class LdapServerComponent
    extends DirectComponentSupport
{
  private final LdapConfigurationManager configuration;

  private final LdapManager ldapManager;

  @Autowired
  public LdapServerComponent(final LdapConfigurationManager configuration, final LdapManager ldapManager) {
    this.configuration = requireNonNull(configuration);
    this.ldapManager = requireNonNull(ldapManager);
  }

  @DirectMethod
  @Timed
  @ExceptionMetered
  @RequiresPermissions("nexus:ldap:read")
  public List<LdapServer> read() {
    return configuration.list().stream().map(LdapServer::forDisplay).toList();
  }

  @DirectMethod
  @Timed
  @ExceptionMetered
  @RequiresPermissions("nexus:ldap:read")
  public List<LdapSchemaTemplate> readTemplates() {
    return LdapSchemaTemplate.TEMPLATES;
  }

  @DirectMethod
  @Timed
  @ExceptionMetered
  @RequiresAuthentication
  @RequiresPermissions("nexus:ldap:create")
  public LdapServer create(final LdapServer server) {
    return configuration.create(server).forDisplay();
  }

  @DirectMethod
  @Timed
  @ExceptionMetered
  @RequiresAuthentication
  @RequiresPermissions("nexus:ldap:update")
  public LdapServer update(final LdapServer server) {
    return configuration.update(nameOf(server.getId()), server).forDisplay();
  }

  @DirectMethod
  @Timed
  @ExceptionMetered
  @RequiresAuthentication
  @RequiresPermissions("nexus:ldap:delete")
  public void remove(final String id) {
    configuration.delete(nameOf(id));
  }

  @DirectMethod
  @Timed
  @ExceptionMetered
  @RequiresAuthentication
  @RequiresPermissions("nexus:ldap:update")
  public void changeOrder(final List<String> orderedIds) {
    Map<String, String> names = configuration.list().stream()
        .collect(Collectors.toMap(LdapServer::getId, LdapServer::getName));
    configuration.changeOrder(orderedIds.stream().map(id -> names.getOrDefault(id, id)).toList());
  }

  @DirectMethod
  @Timed
  @ExceptionMetered
  @RequiresAuthentication
  @RequiresPermissions("nexus:ldap:delete")
  public void clearCache() {
    ldapManager.clearCache();
  }

  @DirectMethod
  @Timed
  @ExceptionMetered
  @RequiresAuthentication
  @RequiresPermissions(value = {"nexus:ldap:create", "nexus:ldap:update"}, logical = Logical.OR)
  public void verifyConnection(final LdapServer server) {
    verify(server, candidate -> {
      ldapManager.verifyConnection(candidate, configuration.systemPassword(candidate, existingName(candidate)));
      return null;
    });
  }

  @DirectMethod
  @Timed
  @ExceptionMetered
  @RequiresAuthentication
  @RequiresPermissions(value = {"nexus:ldap:create", "nexus:ldap:update"}, logical = Logical.OR)
  public List<LdapUser> verifyUserMapping(final LdapServer server) {
    return verify(server, candidate ->
        ldapManager.verifyUserMapping(candidate, configuration.systemPassword(candidate, existingName(candidate))));
  }

  @DirectMethod
  @Timed
  @ExceptionMetered
  @RequiresAuthentication
  @RequiresPermissions(value = {"nexus:ldap:create", "nexus:ldap:update"}, logical = Logical.OR)
  public void verifyLogin(final LdapServer server, final String base64Username, final String base64Password) {
    String username;
    char[] password;
    try {
      username = new String(Base64.getDecoder().decode(base64Username), UTF_8);
      password = new String(Base64.getDecoder().decode(base64Password), UTF_8).toCharArray();
    }
    catch (IllegalArgumentException | NullPointerException e) {
      throw new ValidationErrorsException("Username and password are required");
    }
    boolean ok = verify(server, candidate -> ldapManager.verifyLogin(candidate,
        configuration.systemPassword(candidate, existingName(candidate)), username, password));
    if (!ok) {
      throw new ValidationErrorsException("LDAP login of " + username + " failed");
    }
  }

  private interface Verification<T>
  {
    T apply(LdapServer server) throws NamingException;
  }

  private <T> T verify(final LdapServer server, final Verification<T> verification) {
    LdapServer candidate = server.copy();
    configuration.validate(candidate, existing(candidate));
    try {
      return verification.apply(candidate);
    }
    catch (NamingException e) {
      throw new ValidationErrorsException("Failed to connect to " + candidate.getProtocol() + "://"
          + candidate.getHost() + ":" + candidate.getPort() + ": " + LdapErrors.describe(e));
    }
  }

  private LdapServer existing(final LdapServer server) {
    return server.getId() == null ? null
        : configuration.list().stream().filter(s -> s.getId().equals(server.getId())).findFirst().orElse(null);
  }

  private String existingName(final LdapServer server) {
    LdapServer existing = existing(server);
    return existing == null ? null : existing.getName();
  }

  private String nameOf(final String id) {
    return configuration.list().stream()
        .filter(server -> server.getId().equals(id))
        .map(LdapServer::getName)
        .findFirst()
        .orElseThrow(() -> new ValidationErrorsException("LDAP server " + id + " not found"));
  }
}
