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
package org.sonatype.nexus.usertoken.internal;

import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import org.sonatype.nexus.common.wonderland.AuthTicketService;
import org.sonatype.nexus.rest.Resource;
import org.sonatype.nexus.rest.WebApplicationMessageException;
import org.sonatype.nexus.usertoken.internal.UserTokenService.Token;

import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Response.Status;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authz.annotation.RequiresAuthentication;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.apache.shiro.subject.PrincipalCollection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static jakarta.ws.rs.core.MediaType.APPLICATION_JSON;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Objects.requireNonNull;
import static org.sonatype.nexus.rest.APIConstants.INTERNAL_API_PREFIX;

/**
 * The signed-in user's own user token. Revealing, creating and deleting it needs a fresh authentication ticket
 * ({@code authToken}, base64 encoded), so an unattended session cannot be used to take the token.
 */
@Component
@Path(CurrentUserTokenResource.RESOURCE_URI)
@Produces(APPLICATION_JSON)
public class CurrentUserTokenResource
    implements Resource
{
  public static final String RESOURCE_URI = INTERNAL_API_PREFIX + "/current-user/user-token";

  static final String FEATURE_DISABLED = "User-token feature is not enabled";

  private final UserTokenService userTokens;

  private final AuthTicketService authTickets;

  @Autowired
  public CurrentUserTokenResource(final UserTokenService userTokens, final AuthTicketService authTickets) {
    this.userTokens = requireNonNull(userTokens);
    this.authTickets = requireNonNull(authTickets);
  }

  public record TokenXO(String nameCode, String passCode)
  {
  }

  @GET
  @Path("/attributes")
  @RequiresAuthentication
  @RequiresPermissions("nexus:usertoken-current:read")
  public Map<String, String> attributes() {
    Token token = existing();
    Map<String, String> attributes = new HashMap<>();
    if (token.expires() != null) {
      attributes.put("expirationTimeTimestamp", token.expires().toString());
    }
    return attributes;
  }

  @GET
  @RequiresAuthentication
  @RequiresPermissions("nexus:usertoken-current:read")
  public TokenXO reveal(@QueryParam("authToken") final String authToken) {
    requireTicket(authToken);
    Token token = existing();
    return new TokenXO(token.nameCode(), token.passCode());
  }

  @POST
  @RequiresAuthentication
  @RequiresPermissions("nexus:usertoken-current:read")
  public TokenXO create(@QueryParam("authToken") final String authToken) {
    requireTicket(authToken);
    Token token = userTokens.create(principals());
    return new TokenXO(token.nameCode(), token.passCode());
  }

  @DELETE
  @RequiresAuthentication
  @RequiresPermissions("nexus:usertoken-current:delete")
  public void reset(@QueryParam("authToken") final String authToken) {
    requireTicket(authToken);
    userTokens.reset(principals(), null, null);
  }

  private Token existing() {
    requireEnabled();
    Token token = userTokens.find(principals())
        .orElseThrow(() -> new WebApplicationMessageException(Status.NOT_FOUND, "No user token", APPLICATION_JSON));
    if (userTokens.isExpired(token)) {
      throw new WebApplicationMessageException(Status.GONE, "The user token has expired", APPLICATION_JSON);
    }
    return token;
  }

  private void requireEnabled() {
    if (!userTokens.getSettings().enabled()) {
      throw new WebApplicationMessageException(Status.BAD_REQUEST, FEATURE_DISABLED, APPLICATION_JSON);
    }
  }

  private void requireTicket(final String authToken) {
    requireEnabled();
    String ticket = null;
    if (authToken != null) {
      try {
        ticket = new String(Base64.getDecoder().decode(authToken), UTF_8);
      }
      catch (IllegalArgumentException e) {
        // reported as an invalid ticket below
      }
    }
    if (ticket == null || !authTickets.redeemTicket(ticket)) {
      throw new WebApplicationMessageException(Status.FORBIDDEN, "Invalid authentication ticket", APPLICATION_JSON);
    }
  }

  private static PrincipalCollection principals() {
    return SecurityUtils.getSubject().getPrincipals();
  }
}
