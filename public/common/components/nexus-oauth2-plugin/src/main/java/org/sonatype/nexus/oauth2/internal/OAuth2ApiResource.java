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

import java.util.Map;

import org.sonatype.nexus.common.wonderland.AuthTicketService;
import org.sonatype.nexus.rest.Resource;
import org.sonatype.nexus.rest.WebApplicationMessageException;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Response.Status;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authz.annotation.RequiresAuthentication;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.apache.shiro.session.Session;
import org.apache.shiro.subject.Subject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static jakarta.ws.rs.core.MediaType.APPLICATION_JSON;
import static java.util.Objects.requireNonNull;
import static org.sonatype.nexus.rest.APIConstants.INTERNAL_API_PREFIX;

/**
 * The identity provider settings, as the OAuth 2.0 settings page reads and saves them.
 */
@Component
@Path(OAuth2ApiResource.RESOURCE_URI)
@Consumes(APPLICATION_JSON)
@Produces(APPLICATION_JSON)
public class OAuth2ApiResource
    implements Resource
{
  public static final String RESOURCE_URI = INTERNAL_API_PREFIX + "/oauth2";

  private final OAuth2ConfigurationManager configuration;

  private final AuthTicketService authTickets;

  @Autowired
  public OAuth2ApiResource(final OAuth2ConfigurationManager configuration, final AuthTicketService authTickets) {
    this.configuration = requireNonNull(configuration);
    this.authTickets = requireNonNull(authTickets);
  }

  @GET
  @RequiresAuthentication
  @RequiresPermissions("nexus:oauth2:read")
  public OAuth2Settings get() {
    return configuration.forApi();
  }

  @PUT
  @RequiresAuthentication
  @RequiresPermissions("nexus:oauth2:update")
  public void update(final OAuth2Settings settings) {
    if (settings == null) {
      throw new WebApplicationMessageException(Status.BAD_REQUEST, "A request body is required", APPLICATION_JSON);
    }
    try {
      configuration.save(settings);
    }
    catch (IllegalArgumentException e) {
      throw new WebApplicationMessageException(Status.BAD_REQUEST, e.getMessage(), APPLICATION_JSON);
    }
  }

  /**
   * An authentication ticket for a user who signed in through the identity provider. Such users have no password to
   * re-enter before sensitive actions (like revealing their user token); signing in through the provider stands in.
   */
  @POST
  @Path("/authentication-token")
  @RequiresAuthentication
  public Map<String, String> authenticationToken() {
    Subject subject = SecurityUtils.getSubject();
    // only a browser session the callback started; a user token or npm token of the same user must not mint tickets
    Session session = subject.getSession(false);
    if (!subject.getPrincipals().getRealmNames().contains(OAuth2Realm.NAME) || session == null
        || session.getAttribute(OidcLoginServlet.ID_TOKEN_ATTRIBUTE) == null) {
      throw new WebApplicationMessageException(Status.FORBIDDEN, "Not signed in through the identity provider",
          APPLICATION_JSON);
    }
    return Map.of("token", authTickets.createTicket());
  }
}
