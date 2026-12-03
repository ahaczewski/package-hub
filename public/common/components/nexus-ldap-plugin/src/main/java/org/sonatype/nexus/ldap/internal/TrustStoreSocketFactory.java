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
package org.sonatype.nexus.ldap.internal;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;

import javax.net.SocketFactory;
import javax.net.ssl.SSLSocketFactory;

import static java.util.Objects.requireNonNull;

/**
 * Socket factory JNDI uses for {@code ldaps} connections that trust the Package Hub trust store. JNDI only accepts
 * a class name and calls its static {@code getDefault()}, hence the static delegate.
 */
public class TrustStoreSocketFactory
    extends SocketFactory
{
  private static volatile SSLSocketFactory delegate;

  static void setDelegate(final SSLSocketFactory socketFactory) {
    delegate = requireNonNull(socketFactory);
  }

  public static SocketFactory getDefault() {
    return new TrustStoreSocketFactory();
  }

  private static SSLSocketFactory delegate() {
    return requireNonNull(delegate, "Trust store socket factory not initialised");
  }

  @Override
  public Socket createSocket() throws IOException {
    return delegate().createSocket();
  }

  @Override
  public Socket createSocket(final String host, final int port) throws IOException {
    return delegate().createSocket(host, port);
  }

  @Override
  public Socket createSocket(
      final String host,
      final int port,
      final InetAddress localHost,
      final int localPort) throws IOException
  {
    return delegate().createSocket(host, port, localHost, localPort);
  }

  @Override
  public Socket createSocket(final InetAddress host, final int port) throws IOException {
    return delegate().createSocket(host, port);
  }

  @Override
  public Socket createSocket(
      final InetAddress address,
      final int port,
      final InetAddress localAddress,
      final int localPort) throws IOException
  {
    return delegate().createSocket(address, port, localAddress, localPort);
  }
}
