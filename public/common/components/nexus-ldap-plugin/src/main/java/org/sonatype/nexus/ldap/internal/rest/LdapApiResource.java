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

import java.util.Base64;
import java.util.List;

import javax.annotation.Nullable;
import javax.naming.NamingException;

import org.sonatype.nexus.ldap.internal.LdapConfigurationManager;
import org.sonatype.nexus.ldap.internal.LdapErrors;
import org.sonatype.nexus.ldap.internal.LdapManager;
import org.sonatype.nexus.ldap.internal.LdapSchemaTemplate;
import org.sonatype.nexus.ldap.internal.LdapServerNotFoundException;
import org.sonatype.nexus.ldap.internal.LdapUser;
import org.sonatype.nexus.ldap.internal.persist.LdapServer;
import org.sonatype.nexus.rest.Resource;
import org.sonatype.nexus.rest.WebApplicationMessageException;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;
import org.apache.shiro.authz.annotation.RequiresAuthentication;
import org.apache.shiro.authz.annotation.Logical;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static jakarta.ws.rs.core.MediaType.APPLICATION_JSON;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Objects.requireNonNull;
import static org.sonatype.nexus.rest.APIConstants.V1_API_PREFIX;

/**
 * REST API for LDAP servers, used by the new UI and automation.
 */
@Component
@Path(LdapApiResource.RESOURCE_URI)
@Consumes(APPLICATION_JSON)
@Produces(APPLICATION_JSON)
public class LdapApiResource
    implements Resource
{
  public static final String RESOURCE_URI = V1_API_PREFIX + "/security/ldap";

  private final LdapConfigurationManager configuration;

  private final LdapManager ldapManager;

  @Autowired
  public LdapApiResource(final LdapConfigurationManager configuration, final LdapManager ldapManager) {
    this.configuration = requireNonNull(configuration);
    this.ldapManager = requireNonNull(ldapManager);
  }

  @GET
  @RequiresAuthentication
  @RequiresPermissions("nexus:ldap:read")
  public List<LdapServerApiXO> list() {
    return configuration.list().stream().map(LdapServerApiXO::from).toList();
  }

  @GET
  @Path("/templates")
  @RequiresAuthentication
  @RequiresPermissions("nexus:ldap:read")
  public List<LdapSchemaTemplate> templates() {
    return LdapSchemaTemplate.TEMPLATES;
  }

  @GET
  @Path("/{name}")
  @RequiresAuthentication
  @RequiresPermissions("nexus:ldap:read")
  public LdapServerApiXO get(@PathParam("name") final String name) {
    return configuration.get(name).map(LdapServerApiXO::from).orElseThrow(() -> notFound(name));
  }

  @POST
  @RequiresAuthentication
  @RequiresPermissions("nexus:ldap:create")
  public Response create(final LdapServerApiXO server) {
    configuration.create(requireBody(server).toLdapServer());
    return Response.status(Status.CREATED).build();
  }

  @PUT
  @Path("/{name}")
  @RequiresAuthentication
  @RequiresPermissions("nexus:ldap:update")
  public void update(@PathParam("name") final String name, final LdapServerApiXO server) {
    LdapServer update = requireBody(server).toLdapServer();
    // the new UI addresses a renamed server by its new name; its id still identifies it
    String existingName = configuration.get(name).map(LdapServer::getName)
        .or(() -> configuration.list().stream()
            .filter(stored -> stored.getId().equals(update.getId()))
            .map(LdapServer::getName)
            .findFirst())
        .orElse(name);
    try {
      configuration.update(existingName, update);
    }
    catch (LdapServerNotFoundException e) {
      throw notFound(name);
    }
  }

  @DELETE
  @Path("/{name}")
  @RequiresAuthentication
  @RequiresPermissions("nexus:ldap:delete")
  public void delete(@PathParam("name") final String name) {
    try {
      configuration.delete(name);
    }
    catch (LdapServerNotFoundException e) {
      throw notFound(name);
    }
  }

  @POST
  @Path("/change-order")
  @RequiresAuthentication
  @RequiresPermissions("nexus:ldap:update")
  public void changeOrder(final List<String> names) {
    configuration.changeOrder(names);
  }

  @DELETE
  @Path("/cache")
  @RequiresAuthentication
  @RequiresPermissions("nexus:ldap:delete")
  public void clearCache() {
    ldapManager.clearCache();
  }

  @POST
  @Path("/verify-connection")
  @RequiresAuthentication
  @RequiresPermissions(value = {"nexus:ldap:create", "nexus:ldap:update"}, logical = Logical.OR)
  public void verifyConnection(
      @QueryParam("existingServerName") @Nullable final String existingServerName,
      final LdapServerApiXO server)
  {
    LdapServer candidate = candidate(server, existingServerName);
    try {
      ldapManager.verifyConnection(candidate, configuration.systemPassword(candidate, existingServerName));
    }
    catch (NamingException e) {
      throw failed(candidate, e);
    }
  }

  @POST
  @Path("/verify-user-mapping")
  @RequiresAuthentication
  @RequiresPermissions(value = {"nexus:ldap:create", "nexus:ldap:update"}, logical = Logical.OR)
  public List<LdapUserXO> verifyUserMapping(
      @QueryParam("existingServerName") @Nullable final String existingServerName,
      final LdapServerApiXO server)
  {
    LdapServer candidate = candidate(server, existingServerName);
    try {
      return ldapManager.verifyUserMapping(candidate, configuration.systemPassword(candidate, existingServerName))
          .stream()
          .map(LdapUserXO::from)
          .toList();
    }
    catch (NamingException e) {
      throw failed(candidate, e);
    }
  }

  @POST
  @Path("/verify-login")
  @RequiresAuthentication
  @RequiresPermissions(value = {"nexus:ldap:create", "nexus:ldap:update"}, logical = Logical.OR)
  public void verifyLogin(
      @QueryParam("existingServerName") @Nullable final String existingServerName,
      final LdapVerifyLoginXO request)
  {
    if (request == null || request.base64Username == null || request.base64Password == null) {
      throw new WebApplicationMessageException(Status.BAD_REQUEST, quoted("Username and password are required"),
          APPLICATION_JSON);
    }
    LdapServer candidate = candidate(request.ldapServer, existingServerName);
    String username;
    char[] password;
    try {
      username = new String(Base64.getDecoder().decode(request.base64Username), UTF_8);
      password = new String(Base64.getDecoder().decode(request.base64Password), UTF_8).toCharArray();
    }
    catch (IllegalArgumentException e) {
      throw new WebApplicationMessageException(Status.BAD_REQUEST, quoted("Username and password have to be base64"),
          APPLICATION_JSON);
    }
    boolean ok;
    try {
      ok = ldapManager.verifyLogin(candidate, configuration.systemPassword(candidate, existingServerName), username,
          password);
    }
    catch (NamingException e) {
      throw failed(candidate, e);
    }
    if (!ok) {
      throw new WebApplicationMessageException(Status.BAD_REQUEST, quoted("LDAP login of " + username + " failed"),
          APPLICATION_JSON);
    }
  }

  private LdapServer candidate(final LdapServerApiXO server, @Nullable final String existingServerName) {
    LdapServer candidate = requireBody(server).toLdapServer();
    configuration.validate(candidate, existingServerName == null ? null : configuration.get(existingServerName)
        .orElseThrow(() -> notFound(existingServerName)));
    return candidate;
  }

  private static LdapServerApiXO requireBody(final LdapServerApiXO server) {
    if (server == null) {
      throw new WebApplicationMessageException(Status.BAD_REQUEST, quoted("An LDAP server definition is required"),
          APPLICATION_JSON);
    }
    return server;
  }

  private static WebApplicationMessageException failed(final LdapServer server, final NamingException e) {
    return new WebApplicationMessageException(Status.BAD_REQUEST,
        quoted("Failed to connect to " + server.getProtocol() + "://" + server.getHost() + ":" + server.getPort() + ": "
            + LdapErrors.describe(e)),
        APPLICATION_JSON);
  }

  private static WebApplicationMessageException notFound(final String name) {
    return new WebApplicationMessageException(Status.NOT_FOUND, quoted("LDAP server " + name + " not found"),
        APPLICATION_JSON);
  }

  private static String quoted(final String message) {
    return "\"" + message.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
  }

  /**
   * A user found by verify-user-mapping.
   */
  public record LdapUserXO(String username, String realName, String email, List<String> membership)
  {
    static LdapUserXO from(final LdapUser user) {
      return new LdapUserXO(user.username(), user.realName(), user.email(), List.copyOf(user.membership()));
    }
  }

  /**
   * Credentials to try against a server definition, base64 encoded so any character survives.
   */
  public static class LdapVerifyLoginXO
  {
    public String base64Username;

    public String base64Password;

    public LdapServerApiXO ldapServer;
  }
}
