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
package org.sonatype.nexus.repository.pypi.datastore.internal;

import org.apache.http.HttpHost;
import org.apache.http.HttpResponse;
import org.apache.http.auth.AuthScope;
import org.apache.http.auth.Credentials;
import org.apache.http.auth.UsernamePasswordCredentials;
import org.apache.http.client.CredentialsProvider;
import org.apache.http.client.HttpClient;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.Configurable;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.methods.HttpUriRequest;
import org.apache.http.client.protocol.HttpClientContext;
import org.apache.http.conn.routing.HttpRoute;
import org.apache.http.impl.client.BasicCredentialsProvider;
import org.apache.http.protocol.BasicHttpContext;
import org.apache.http.protocol.HttpContext;
import org.junit.jupiter.api.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.sameInstance;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

class RemoteHostCredentialsTest
{
  private final Credentials credentials = new UsernamePasswordCredentials("user", "secret");

  @Test
  void credentialsAreOnlyOfferedToTheRemoteHostAndTheHttpProxy() throws Exception {
    HttpClient client = mock(HttpClient.class);
    when(client.execute(any(HttpUriRequest.class), any(HttpContext.class))).thenAnswer(invocation -> {
      // what HttpClient does with its default provider when the context has none
      BasicCredentialsProvider provider = new BasicCredentialsProvider();
      provider.setCredentials(AuthScope.ANY, credentials);
      invocation.<HttpContext>getArgument(1).setAttribute(HttpClientContext.CREDS_PROVIDER, provider);
      return mock(HttpResponse.class);
    });
    HttpContext context = new BasicHttpContext();

    RemoteHostCredentials.limitTo(client, "pypi.org")
        .execute(new HttpGet("https://files.pythonhosted.org/packages/x.whl"), context);

    CredentialsProvider provider = (CredentialsProvider) context.getAttribute(HttpClientContext.CREDS_PROVIDER);
    assertThat(provider.getCredentials(new AuthScope("pypi.org", 443)), sameInstance(credentials));
    assertThat(provider.getCredentials(new AuthScope("PyPI.org", 443)), sameInstance(credentials));
    assertThat(provider.getCredentials(new AuthScope("files.pythonhosted.org", 443)), nullValue());
    assertThat(provider.getCredentials(new AuthScope("proxy.example", 3128)), nullValue());

    context.setAttribute(HttpClientContext.HTTP_ROUTE, new HttpRoute(new HttpHost("files.pythonhosted.org", 443,
        "https"), null, new HttpHost("proxy.example", 3128), true));
    assertThat(provider.getCredentials(new AuthScope("proxy.example", 3128)), sameInstance(credentials));
    assertThat(provider.getCredentials(new AuthScope("files.pythonhosted.org", 443)), nullValue());
  }

  @Test
  void keepsTheClientConfiguration() {
    RequestConfig config = RequestConfig.custom().setSocketTimeout(1234).build();
    HttpClient configurable = mock(HttpClient.class, withSettings().extraInterfaces(Configurable.class));
    when(((Configurable) configurable).getConfig()).thenReturn(config);

    assertThat(((Configurable) RemoteHostCredentials.limitTo(configurable, "pypi.org")).getConfig(),
        sameInstance(config));
    assertThat(((Configurable) RemoteHostCredentials.limitTo(mock(HttpClient.class), "pypi.org")).getConfig(),
        equalTo(null));
  }
}
