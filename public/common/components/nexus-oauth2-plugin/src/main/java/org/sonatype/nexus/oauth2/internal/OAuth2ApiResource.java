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

import org.sonatype.nexus.rest.Resource;
import org.sonatype.nexus.rest.WebApplicationMessageException;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Response.Status;
import org.apache.shiro.authz.annotation.RequiresAuthentication;
import org.apache.shiro.authz.annotation.RequiresPermissions;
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
  public static final String RESOURCE_URI = INTERNAL_API_PREFIX + "/ui/oauth2";

  private final OAuth2ConfigurationManager configuration;

  @Autowired
  public OAuth2ApiResource(final OAuth2ConfigurationManager configuration) {
    this.configuration = requireNonNull(configuration);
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
}
