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

import java.util.Optional;

import org.sonatype.nexus.capability.CapabilityReference;
import org.sonatype.nexus.capability.CapabilityRegistry;
import org.sonatype.nexus.rest.Resource;
import org.sonatype.nexus.rest.WebApplicationMessageException;
import org.sonatype.nexus.usertoken.internal.UserTokenCapabilityDescriptor.Configuration;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import org.apache.shiro.authz.annotation.RequiresAuthentication;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static jakarta.ws.rs.core.MediaType.APPLICATION_JSON;
import static jakarta.ws.rs.core.Response.Status.BAD_REQUEST;
import static java.util.Objects.requireNonNull;
import static org.sonatype.nexus.rest.APIConstants.V1_API_PREFIX;

/**
 * Administers user tokens: whether they are enabled, whether repository content requires them, their expiry, and
 * resetting every token at once.
 */
@Component
@Path(UserTokensApiResource.RESOURCE_URI)
@Consumes(APPLICATION_JSON)
@Produces(APPLICATION_JSON)
public class UserTokensApiResource
    implements Resource
{
  public static final String RESOURCE_URI = V1_API_PREFIX + "/security/user-tokens";

  static final int MAX_EXPIRATION_DAYS = 999;

  private final CapabilityRegistry capabilities;

  private final UserTokenService userTokens;

  @Autowired
  public UserTokensApiResource(final CapabilityRegistry capabilities, final UserTokenService userTokens) {
    this.capabilities = requireNonNull(capabilities);
    this.userTokens = requireNonNull(userTokens);
  }

  public record SettingsXO(boolean enabled, boolean protectContent, boolean expirationEnabled, int expirationDays)
  {
    static SettingsXO from(final UserTokenService.Settings settings) {
      return new SettingsXO(settings.enabled(), settings.protectContent(), settings.expirationEnabled(),
          settings.expirationDays());
    }
  }

  @GET
  @RequiresAuthentication
  @RequiresPermissions("nexus:usertoken-settings:read")
  public SettingsXO get() {
    return SettingsXO.from(read());
  }

  @PUT
  @RequiresAuthentication
  @RequiresPermissions("nexus:usertoken-settings:update")
  public SettingsXO update(final SettingsXO settings) {
    if (settings == null) {
      throw new WebApplicationMessageException(BAD_REQUEST, "A request body is required", APPLICATION_JSON);
    }
    if (settings.expirationDays() < 1 || settings.expirationDays() > MAX_EXPIRATION_DAYS) {
      throw new WebApplicationMessageException(BAD_REQUEST,
          "Expiration days must be between 1 and " + MAX_EXPIRATION_DAYS, APPLICATION_JSON);
    }
    UserTokenService.Settings updated = new UserTokenService.Settings(settings.enabled(), settings.protectContent(),
        settings.expirationEnabled(), settings.expirationDays());
    Optional<CapabilityReference> existing = capability();
    if (existing.isPresent()) {
      capabilities.update(existing.get().context().id(), updated.enabled(), null,
          Configuration.toProperties(updated));
    }
    else {
      capabilities.addNonExposed(UserTokenCapabilityDescriptor.TYPE, updated.enabled(), null,
          Configuration.toProperties(updated));
    }
    return SettingsXO.from(read());
  }

  @DELETE
  @RequiresAuthentication
  @RequiresPermissions("nexus:usertoken-users:delete")
  public void resetAll() {
    userTokens.resetAll();
  }

  private UserTokenService.Settings read() {
    return capability()
        .map(reference -> new Configuration(reference.context().properties())
            .toSettings(reference.context().isEnabled()))
        .orElse(UserTokenService.Settings.DISABLED);
  }

  private Optional<CapabilityReference> capability() {
    return capabilities.get(reference -> UserTokenCapabilityDescriptor.TYPE.equals(reference.context().type()))
        .stream()
        .map(CapabilityReference.class::cast)
        .findFirst();
  }
}
