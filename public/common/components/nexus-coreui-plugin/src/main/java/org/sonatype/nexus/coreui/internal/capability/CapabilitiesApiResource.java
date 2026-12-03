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
package org.sonatype.nexus.coreui.internal.capability;

import java.util.List;
import java.util.Map;

import org.sonatype.nexus.capability.CapabilityNotFoundException;
import org.sonatype.nexus.rest.Resource;
import org.sonatype.nexus.rest.WebApplicationMessageException;

import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import org.apache.shiro.authz.annotation.RequiresAuthentication;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static jakarta.ws.rs.core.MediaType.APPLICATION_JSON;
import static jakarta.ws.rs.core.Response.Status.BAD_REQUEST;
import static jakarta.ws.rs.core.Response.Status.NOT_FOUND;
import static java.util.Objects.requireNonNull;
import static org.sonatype.nexus.rest.APIConstants.V1_API_PREFIX;

/**
 * Manages capabilities. Passwords are returned as a placeholder, which an update accepts as "unchanged".
 */
@Component
@Path(CapabilitiesApiResource.RESOURCE_URI)
@Consumes(APPLICATION_JSON)
@Produces(APPLICATION_JSON)
public class CapabilitiesApiResource
    implements Resource
{
  static final String RESOURCE_URI = V1_API_PREFIX + "/capabilities";

  private final CapabilityComponent capabilities;

  @Autowired
  public CapabilitiesApiResource(final CapabilityComponent capabilities) {
    this.capabilities = requireNonNull(capabilities);
  }

  public record CapabilityRequestXO(
      String type,
      Boolean enabled,
      String notes,
      Map<String, String> properties)
  {
  }

  public record CapabilityResponseXO(
      String id,
      String type,
      String typeName,
      String notes,
      Boolean enabled,
      Boolean active,
      Boolean error,
      String state,
      String stateDescription,
      String description,
      String status,
      Map<String, String> properties,
      Map<String, String> tags)
  {
    static CapabilityResponseXO from(final CapabilityXO xo) {
      return new CapabilityResponseXO(xo.getId(), xo.getTypeId(), xo.getTypeName(), xo.getNotes(), xo.getEnabled(),
          xo.getActive(), xo.getError(), xo.getState(), xo.getStateDescription(), xo.getDescription(), xo.getStatus(),
          xo.getProperties(), xo.getTags());
    }
  }

  @GET
  @RequiresPermissions("nexus:capabilities:read")
  public List<CapabilityResponseXO> list() {
    return capabilities.read().stream().map(CapabilityResponseXO::from).toList();
  }

  @GET
  @Path("/types")
  @RequiresPermissions("nexus:capabilities:read")
  public List<CapabilityTypeXO> types() {
    return capabilities.readTypes();
  }

  @GET
  @Path("/{id}")
  @RequiresPermissions("nexus:capabilities:read")
  public CapabilityResponseXO get(@PathParam("id") final String id) {
    return list().stream()
        .filter(capability -> capability.id().equals(id))
        .findFirst()
        .orElseThrow(() -> notFound(id));
  }

  @POST
  @RequiresAuthentication
  @RequiresPermissions("nexus:capabilities:create")
  public CapabilityResponseXO create(@NotNull final CapabilityRequestXO request) {
    return CapabilityResponseXO.from(capabilities.create(toCapability(null, request)));
  }

  @PUT
  @Path("/{id}")
  @RequiresAuthentication
  @RequiresPermissions("nexus:capabilities:update")
  public CapabilityResponseXO update(@PathParam("id") final String id, @NotNull final CapabilityRequestXO request) {
    try {
      return CapabilityResponseXO.from(capabilities.update(toCapability(id, request)));
    }
    catch (CapabilityNotFoundException e) {
      throw notFound(id);
    }
  }

  @DELETE
  @Path("/{id}")
  @RequiresAuthentication
  @RequiresPermissions("nexus:capabilities:delete")
  public void delete(@PathParam("id") final String id) {
    try {
      capabilities.remove(id);
    }
    catch (CapabilityNotFoundException e) {
      throw notFound(id);
    }
    catch (IllegalArgumentException e) {
      throw new WebApplicationMessageException(BAD_REQUEST, e.getMessage(), APPLICATION_JSON);
    }
  }

  private static WebApplicationMessageException notFound(final String id) {
    return new WebApplicationMessageException(NOT_FOUND, "Capability not found: " + id, APPLICATION_JSON);
  }

  private static CapabilityXO toCapability(final String id, final CapabilityRequestXO request) {
    CapabilityXO capability = new CapabilityXO();
    capability.setId(id);
    capability.setTypeId(request.type());
    capability.setEnabled(request.enabled());
    capability.setNotes(request.notes());
    capability.setProperties(request.properties() == null ? Map.of() : request.properties());
    return capability;
  }
}
