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
package com.sonatype.nexus.ssl.plugin.internal.ui;

import java.io.IOException;
import java.util.List;

import org.sonatype.nexus.rest.Resource;
import org.sonatype.nexus.rest.WebApplicationMessageException;
import org.sonatype.nexus.ssl.KeyNotFoundException;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import org.apache.shiro.authz.annotation.RequiresAuthentication;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static jakarta.ws.rs.core.MediaType.APPLICATION_JSON;
import static jakarta.ws.rs.core.MediaType.WILDCARD;
import static jakarta.ws.rs.core.Response.Status.BAD_REQUEST;
import static jakarta.ws.rs.core.Response.Status.NOT_FOUND;
import static java.util.Objects.requireNonNull;
import static org.sonatype.nexus.rest.APIConstants.V1_API_PREFIX;

/**
 * Manages the certificates trusted for outbound connections. A certificate is identified by its fingerprint.
 */
@Component
@Path(SslCertificatesApiResource.RESOURCE_URI)
@Produces(APPLICATION_JSON)
public class SslCertificatesApiResource
    implements Resource
{
  static final String RESOURCE_URI = V1_API_PREFIX + "/security/ssl";

  private final CertificateComponent certificates;

  private final TrustStoreComponent trustStore;

  @Autowired
  public SslCertificatesApiResource(final CertificateComponent certificates, final TrustStoreComponent trustStore) {
    this.certificates = requireNonNull(certificates);
    this.trustStore = requireNonNull(trustStore);
  }

  /**
   * Retrieves the certificate a remote host presents, without trusting it.
   */
  @GET
  @RequiresAuthentication
  @RequiresPermissions("nexus:ssl-truststore:read")
  public CertificateXO retrieve(
      @QueryParam("host") final String host,
      @QueryParam("port") final Integer port,
      @QueryParam("protocolHint") final String protocolHint) throws Exception
  {
    try {
      return certificates.retrieveFromHost(host, port, protocolHint);
    }
    catch (IOException e) {
      throw new WebApplicationMessageException(BAD_REQUEST, String.valueOf(e.getMessage()), APPLICATION_JSON);
    }
  }

  @GET
  @Path("/truststore")
  @RequiresPermissions("nexus:ssl-truststore:read")
  public List<CertificateXO> list() throws Exception {
    return trustStore.read();
  }

  // the UI sends the PEM without declaring it as text
  @POST
  @Path("/truststore")
  @Consumes(WILDCARD)
  @RequiresAuthentication
  @RequiresPermissions("nexus:ssl-truststore:create")
  public CertificateXO add(final String pem) throws Exception {
    return trustStore.create(pem);
  }

  @DELETE
  @Path("/truststore/{id}")
  @RequiresAuthentication
  @RequiresPermissions("nexus:ssl-truststore:delete")
  public void remove(@PathParam("id") final String id) throws Exception {
    try {
      trustStore.remove(id);
    }
    catch (KeyNotFoundException e) {
      throw new WebApplicationMessageException(NOT_FOUND, "Certificate not found: " + id, APPLICATION_JSON);
    }
  }
}
