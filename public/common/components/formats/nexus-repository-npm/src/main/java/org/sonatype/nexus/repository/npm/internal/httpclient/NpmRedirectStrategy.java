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
package org.sonatype.nexus.repository.npm.internal.httpclient;

import java.net.URI;

import org.sonatype.nexus.httpclient.internal.NexusRedirectStrategy;
import org.sonatype.nexus.repository.npm.internal.NpmFormat;
import org.sonatype.nexus.validation.ssrf.AntiSsrfService;

import org.apache.http.Header;
import org.apache.http.HttpHeaders;
import org.apache.http.HttpHost;
import org.apache.http.HttpRequest;
import org.apache.http.HttpResponse;
import org.apache.http.ProtocolException;
import org.apache.http.client.methods.HttpRequestWrapper;
import org.apache.http.client.methods.HttpUriRequest;
import org.apache.http.client.protocol.HttpClientContext;
import org.apache.http.client.utils.URIUtils;
import org.apache.http.protocol.HttpContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * Keeps the remote's bearer token from following redirects to other hosts. Besides leaking it, storage services that
 * registries redirect to (GitHub's to AWS) refuse requests with both a token and a signed URL.
 *
 * @since 3.30
 */
@Component
@Qualifier(NpmFormat.NAME)
public class NpmRedirectStrategy
    extends NexusRedirectStrategy
{
  @Autowired
  public NpmRedirectStrategy(final AntiSsrfService antiSsrfService) {
    super(antiSsrfService);
  }

  @Override
  public HttpUriRequest getRedirect(final HttpRequest request, final HttpResponse response, final HttpContext context)
      throws ProtocolException
  {
    HttpUriRequest redirect = super.getRedirect(request, response, context);
    URI source = URI.create(HttpClientContext.adapt(context).getTargetHost().toURI());
    boolean sameOrigin = sameOrigin(source, redirect.getURI());
    HttpRequest original = request instanceof HttpRequestWrapper wrapper ? wrapper.getOriginal() : request;
    // the client copies all headers of the first request to a redirect that has none
    redirect.setHeader(HttpHeaders.ACCEPT, "*/*");
    for (Header header : original.getAllHeaders()) {
      if (sameOrigin || !HttpHeaders.AUTHORIZATION.equalsIgnoreCase(header.getName())) {
        redirect.setHeader(header);
      }
    }
    return redirect;
  }

  /**
   * Whether credentials for one URI may be sent to the other: the same server, or its upgrade from http to https.
   */
  public static boolean sameOrigin(final URI from, final URI to) {
    // unlike URI.getHost, extractHost knows host names with underscores
    HttpHost a = URIUtils.extractHost(from);
    HttpHost b = URIUtils.extractHost(to);
    return a != null && b != null && a.getHostName().equalsIgnoreCase(b.getHostName())
        && (a.getSchemeName().equals(b.getSchemeName()) && port(a) == port(b) || port(a) == 80 && port(b) == 443);
  }

  private static int port(final HttpHost host) {
    if (host.getPort() != -1) {
      return host.getPort();
    }
    return "https".equals(host.getSchemeName()) ? 443 : 80;
  }
}
