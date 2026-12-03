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

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;

import javax.annotation.Nullable;

import org.apache.http.HttpHost;
import org.apache.http.auth.AuthScope;
import org.apache.http.auth.Credentials;
import org.apache.http.client.CredentialsProvider;
import org.apache.http.client.HttpClient;
import org.apache.http.client.methods.Configurable;
import org.apache.http.client.protocol.HttpClientContext;
import org.apache.http.conn.routing.RouteInfo;
import org.apache.http.protocol.HttpContext;

/**
 * Keeps a proxy repository's remote credentials to its remote host and HTTP proxy.
 *
 * Project pages may link files on any host, while the repository's HTTP client offers its credentials to every
 * host. Wrapping the client with {@link #limitTo} hides the credentials from all other hosts, including hosts reached
 * through redirects.
 */
final class RemoteHostCredentials
    implements CredentialsProvider
{
  private final CredentialsProvider delegate;

  private final String remoteHost;

  private final HttpContext context;

  private RemoteHostCredentials(final CredentialsProvider delegate, final String remoteHost, final HttpContext context) {
    this.delegate = delegate;
    this.remoteHost = remoteHost;
    this.context = context;
  }

  /**
   * Returns a client behaving like {@code client}, except that credentials are only offered to {@code remoteHost} and
   * to the HTTP proxy of the request route.
   */
  static HttpClient limitTo(final HttpClient client, final String remoteHost) {
    return (HttpClient) Proxy.newProxyInstance(RemoteHostCredentials.class.getClassLoader(),
        new Class<?>[]{HttpClient.class, Configurable.class}, (proxy, method, args) -> {
          if (method.getDeclaringClass() == Configurable.class) {
            return client instanceof Configurable configurable ? configurable.getConfig() : null;
          }
          for (int i = 0; args != null && i < args.length; i++) {
            if (args[i] instanceof HttpContext httpContext) {
              args[i] = scoped(httpContext, remoteHost);
            }
          }
          try {
            return method.invoke(client, args);
          }
          catch (InvocationTargetException e) {
            throw e.getCause();
          }
        });
  }

  private static HttpContext scoped(final HttpContext context, final String remoteHost) {
    return new HttpContext()
    {
      @Override
      public Object getAttribute(final String id) {
        return context.getAttribute(id);
      }

      @Override
      public void setAttribute(final String id, final Object value) {
        context.setAttribute(id, HttpClientContext.CREDS_PROVIDER.equals(id) && value instanceof CredentialsProvider
            provider ? new RemoteHostCredentials(provider, remoteHost, context) : value);
      }

      @Override
      public Object removeAttribute(final String id) {
        return context.removeAttribute(id);
      }
    };
  }

  @Nullable
  @Override
  public Credentials getCredentials(final AuthScope authScope) {
    String host = authScope.getHost();
    return host == null || host.equalsIgnoreCase(remoteHost) || host.equalsIgnoreCase(proxyHost())
        ? delegate.getCredentials(authScope)
        : null;
  }

  @Nullable
  private String proxyHost() {
    RouteInfo route = HttpClientContext.adapt(context).getHttpRoute();
    HttpHost proxy = route == null ? null : route.getProxyHost();
    return proxy == null ? null : proxy.getHostName();
  }

  @Override
  public void setCredentials(final AuthScope authScope, final Credentials credentials) {
    delegate.setCredentials(authScope, credentials);
  }

  @Override
  public void clear() {
    delegate.clear();
  }
}
