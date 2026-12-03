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
package org.sonatype.nexus.repository.docker.internal;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nullable;

import org.sonatype.nexus.bootstrap.entrypoint.jetty.JettyServer;
import org.sonatype.nexus.bootstrap.jetty.ConnectorConfiguration;

import org.eclipse.jetty.http.HttpScheme;
import org.eclipse.jetty.server.HttpConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Opens the dedicated ports of docker repositories and tells which repository a port belongs to.
 */
@Component
public class DockerConnectors
{
  private static final Logger log = LoggerFactory.getLogger(DockerConnectors.class);

  private final JettyServer jettyServer;

  private final Map<Integer, String> repositoriesByPort = new ConcurrentHashMap<>();

  private final Map<String, List<Connector>> connectorsByRepository = new ConcurrentHashMap<>();

  private record Connector(HttpScheme scheme, int port)
      implements ConnectorConfiguration
  {
    @Override
    public HttpScheme getScheme() {
      return scheme;
    }

    @Override
    public int getPort() {
      return port;
    }

    @Override
    public HttpConfiguration customize(final HttpConfiguration configuration) {
      return new HttpConfiguration(configuration);
    }
  }

  @Autowired
  public DockerConnectors(@Lazy final JettyServer jettyServer) {
    this.jettyServer = requireNonNull(jettyServer);
  }

  public synchronized void open(final String repository, @Nullable final Integer httpPort,
      @Nullable final Integer httpsPort)
  {
    close(repository);
    List<Connector> opened = new ArrayList<>();
    open(repository, HttpScheme.HTTP, httpPort, opened);
    open(repository, HttpScheme.HTTPS, httpsPort, opened);
    connectorsByRepository.put(repository, opened);
  }

  private void open(final String repository, final HttpScheme scheme, @Nullable final Integer port,
      final List<Connector> opened)
  {
    if (port == null) {
      return;
    }
    String owner = repositoriesByPort.get(port);
    if (owner != null) {
      log.error("Docker repository {} cannot use port {}, repository {} already does", repository, port, owner);
      return;
    }
    Connector connector = new Connector(scheme, port);
    try {
      jettyServer.addCustomConnector(connector);
      repositoriesByPort.put(port, repository);
      opened.add(connector);
      log.info("Docker repository {} listens on {} port {}", repository, scheme, port);
    }
    catch (RuntimeException e) {
      log.error("Docker repository {} could not open {} port {}: {}", repository, scheme, port, e.getMessage());
    }
  }

  public synchronized void close(final String repository) {
    List<Connector> opened = connectorsByRepository.remove(repository);
    if (opened == null) {
      return;
    }
    for (Connector connector : opened) {
      repositoriesByPort.remove(connector.port());
      try {
        jettyServer.removeCustomConnector(connector);
      }
      catch (RuntimeException e) {
        log.warn("Docker repository {} could not close port {}", repository, connector.port(), e);
      }
    }
  }

  public Optional<String> repository(final int port) {
    return Optional.ofNullable(repositoriesByPort.get(port));
  }
}
