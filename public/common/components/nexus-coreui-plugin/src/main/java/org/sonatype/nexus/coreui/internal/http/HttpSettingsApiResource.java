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
package org.sonatype.nexus.coreui.internal.http;

import java.util.HashSet;
import java.util.Set;

import org.sonatype.nexus.coreui.HttpSettingsComponent;
import org.sonatype.nexus.coreui.HttpSettingsXO;
import org.sonatype.nexus.rest.Resource;
import org.sonatype.nexus.rest.WebApplicationMessageException;

import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import org.apache.shiro.authz.annotation.RequiresAuthentication;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static com.google.common.base.Strings.emptyToNull;
import static com.google.common.base.Strings.isNullOrEmpty;
import static jakarta.ws.rs.core.MediaType.APPLICATION_JSON;
import static jakarta.ws.rs.core.Response.Status.BAD_REQUEST;
import static java.util.Objects.requireNonNull;
import static org.sonatype.nexus.rest.APIConstants.V1_API_PREFIX;

/**
 * Manages the outbound HTTP settings. Passwords are returned as a placeholder, which an update accepts as "unchanged".
 */
@Component
@Path(HttpSettingsApiResource.RESOURCE_URI)
@Consumes(APPLICATION_JSON)
@Produces(APPLICATION_JSON)
public class HttpSettingsApiResource
    implements Resource
{
  static final String RESOURCE_URI = V1_API_PREFIX + "/http";

  private static final AuthXO NO_AUTH = new AuthXO(false, null, null, null, null);

  private static final ProxyXO NO_PROXY = new ProxyXO(false, null, null, NO_AUTH);

  private final HttpSettingsComponent settings;

  @Autowired
  public HttpSettingsApiResource(final HttpSettingsComponent settings) {
    this.settings = requireNonNull(settings);
  }

  public record AuthXO(boolean enabled, String username, String password, String ntlmHost, String ntlmDomain)
  {
  }

  public record ProxyXO(boolean enabled, String host, Integer port, AuthXO authInfo)
  {
  }

  public record SettingsXO(
      String userAgent,
      Integer timeout,
      Integer retries,
      ProxyXO httpProxy,
      ProxyXO httpsProxy,
      Set<String> nonProxyHosts)
  {
  }

  @GET
  @RequiresPermissions("nexus:settings:read")
  public SettingsXO get() {
    HttpSettingsXO xo = settings.read();
    return new SettingsXO(xo.getUserAgentSuffix(), xo.getTimeout(), xo.getRetries(),
        new ProxyXO(isTrue(xo.getHttpEnabled()), xo.getHttpHost(), xo.getHttpPort(),
            new AuthXO(isTrue(xo.getHttpAuthEnabled()), xo.getHttpAuthUsername(), xo.getHttpAuthPassword(),
                xo.getHttpAuthNtlmHost(), xo.getHttpAuthNtlmDomain())),
        new ProxyXO(isTrue(xo.getHttpsEnabled()), xo.getHttpsHost(), xo.getHttpsPort(),
            new AuthXO(isTrue(xo.getHttpsAuthEnabled()), xo.getHttpsAuthUsername(), xo.getHttpsAuthPassword(),
                xo.getHttpsAuthNtlmHost(), xo.getHttpsAuthNtlmDomain())),
        xo.getNonProxyHosts() == null ? Set.of() : xo.getNonProxyHosts());
  }

  @PUT
  @RequiresAuthentication
  @RequiresPermissions("nexus:settings:update")
  public void update(@NotNull final SettingsXO request) {
    validate(request.httpProxy());
    validate(request.httpsProxy());
    HttpSettingsXO xo = new HttpSettingsXO();
    xo.setUserAgentSuffix(request.userAgent());
    xo.setTimeout(request.timeout());
    xo.setRetries(request.retries());

    ProxyXO http = request.httpProxy() == null ? NO_PROXY : request.httpProxy();
    AuthXO httpAuth = http.authInfo() == null ? NO_AUTH : http.authInfo();
    xo.setHttpEnabled(http.enabled());
    xo.setHttpHost(emptyToNull(http.host()));
    xo.setHttpPort(http.port());
    xo.setHttpAuthEnabled(httpAuth.enabled());
    xo.setHttpAuthUsername(httpAuth.username());
    xo.setHttpAuthPassword(httpAuth.password());
    // any value here, even an empty one, selects NTLM authentication
    xo.setHttpAuthNtlmHost(emptyToNull(httpAuth.ntlmHost()));
    xo.setHttpAuthNtlmDomain(emptyToNull(httpAuth.ntlmDomain()));

    ProxyXO https = request.httpsProxy() == null ? NO_PROXY : request.httpsProxy();
    AuthXO httpsAuth = https.authInfo() == null ? NO_AUTH : https.authInfo();
    xo.setHttpsEnabled(https.enabled());
    xo.setHttpsHost(emptyToNull(https.host()));
    xo.setHttpsPort(https.port());
    xo.setHttpsAuthEnabled(httpsAuth.enabled());
    xo.setHttpsAuthUsername(httpsAuth.username());
    xo.setHttpsAuthPassword(httpsAuth.password());
    xo.setHttpsAuthNtlmHost(emptyToNull(httpsAuth.ntlmHost()));
    xo.setHttpsAuthNtlmDomain(emptyToNull(httpsAuth.ntlmDomain()));

    if (request.nonProxyHosts() != null && !request.nonProxyHosts().isEmpty()) {
      xo.setNonProxyHosts(new HashSet<>(request.nonProxyHosts()));
    }
    settings.update(xo);
  }

  private static void validate(final ProxyXO proxy) {
    if (proxy != null && proxy.enabled() && (isNullOrEmpty(proxy.host()) || proxy.port() == null)) {
      throw new WebApplicationMessageException(BAD_REQUEST, "An enabled proxy needs a host and a port",
          APPLICATION_JSON);
    }
  }

  private static boolean isTrue(final Boolean value) {
    return Boolean.TRUE.equals(value);
  }
}
