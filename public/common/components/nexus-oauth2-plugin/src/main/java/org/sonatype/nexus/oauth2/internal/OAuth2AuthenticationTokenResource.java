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
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Response.Status;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authz.annotation.RequiresAuthentication;
import org.apache.shiro.session.Session;
import org.apache.shiro.subject.Subject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static jakarta.ws.rs.core.MediaType.APPLICATION_JSON;
import static java.util.Objects.requireNonNull;
import static org.sonatype.nexus.rest.APIConstants.INTERNAL_API_PREFIX;

/**
 * Lets users who signed in through the identity provider confirm sensitive actions.
 */
@Component
@Path(OAuth2AuthenticationTokenResource.RESOURCE_URI)
@Consumes(APPLICATION_JSON)
@Produces(APPLICATION_JSON)
public class OAuth2AuthenticationTokenResource
    implements Resource
{
  public static final String RESOURCE_URI = INTERNAL_API_PREFIX + "/oauth2/authentication-token";

  private final AuthTicketService authTickets;

  @Autowired
  public OAuth2AuthenticationTokenResource(final AuthTicketService authTickets) {
    this.authTickets = requireNonNull(authTickets);
  }

  /**
   * An authentication ticket for a user who signed in through the identity provider. Such users have no password to
   * re-enter before sensitive actions (like revealing their user token); signing in through the provider stands in.
   */
  @POST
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
