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

import org.sonatype.nexus.rest.Resource;
import org.sonatype.nexus.rest.WebApplicationMessageException;
import org.sonatype.nexus.security.SecuritySystem;
import org.sonatype.nexus.security.user.NoSuchUserManagerException;
import org.sonatype.nexus.security.user.UserManager;

import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Response.Status;
import org.apache.shiro.authz.annotation.RequiresAuthentication;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.apache.shiro.subject.PrincipalCollection;
import org.apache.shiro.subject.SimplePrincipalCollection;
import org.apache.shiro.subject.Subject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static jakarta.ws.rs.core.MediaType.APPLICATION_JSON;
import static java.util.Objects.requireNonNull;
import static org.sonatype.nexus.rest.APIConstants.V1_API_PREFIX;

/**
 * Resets another user's token, and the format tokens that may have been issued for it. {@code realm} is the user's
 * source as the Users page shows it ({@code default}, {@code LDAP}, {@code OAuth2}, ...).
 */
@Component
@Path(UserTokenResetApiResource.RESOURCE_URI)
@Produces(APPLICATION_JSON)
public class UserTokenResetApiResource
    implements Resource
{
  public static final String RESOURCE_URI = V1_API_PREFIX + "/security/users/{userId}/{realm}/user-token-reset";

  private final SecuritySystem securitySystem;

  private final UserTokenService userTokens;

  @Autowired
  public UserTokenResetApiResource(final SecuritySystem securitySystem, final UserTokenService userTokens) {
    this.securitySystem = requireNonNull(securitySystem);
    this.userTokens = requireNonNull(userTokens);
  }

  @DELETE
  @RequiresAuthentication
  @RequiresPermissions("nexus:usertoken-users:delete")
  public void reset(@PathParam("userId") final String userId, @PathParam("realm") final String source) {
    UserManager userManager;
    try {
      userManager = securitySystem.getUserManager(source);
    }
    catch (NoSuchUserManagerException e) {
      throw new WebApplicationMessageException(Status.NOT_FOUND, "Unknown user source " + source, APPLICATION_JSON);
    }
    PrincipalCollection principals = new SimplePrincipalCollection(userId, userManager.getAuthenticationRealmName());
    Subject admin = securitySystem.getSubject();
    userTokens.reset(principals, String.valueOf(admin.getPrincipal()),
        admin.getPrincipals().getRealmNames().stream().findFirst().orElse(null));
  }
}
