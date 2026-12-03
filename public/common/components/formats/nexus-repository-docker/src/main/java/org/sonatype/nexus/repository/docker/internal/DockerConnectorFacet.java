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

import javax.annotation.Nullable;

import org.sonatype.nexus.repository.Facet;
import org.sonatype.nexus.repository.FacetSupport;
import org.sonatype.nexus.repository.config.Configuration;
import org.sonatype.nexus.repository.config.ConfigurationFacet;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Holds how clients reach the repository ({@code docker} attributes): path based routing on the main port, and an
 * optional dedicated HTTP or HTTPS port opened while the repository runs.
 */
@Facet.Exposed
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class DockerConnectorFacet
    extends FacetSupport
{
  public static final String CONFIG_KEY = "docker";

  public static class Config
  {
    @Nullable
    @Min(1)
    @Max(65535)
    public Integer httpPort;

    @Nullable
    @Min(1)
    @Max(65535)
    public Integer httpsPort;

    @Nullable
    public Boolean forceBasicAuth;

    @Nullable
    public Boolean pathEnabled;

    @Nullable
    public Boolean v1Enabled;
  }

  private final DockerConnectors connectors;

  private Config config = new Config();

  @Autowired
  public DockerConnectorFacet(final DockerConnectors connectors) {
    this.connectors = requireNonNull(connectors);
  }

  @Override
  protected void doValidate(final Configuration configuration) throws Exception {
    facet(ConfigurationFacet.class).validateSection(configuration, CONFIG_KEY, Config.class);
  }

  @Override
  protected void doConfigure(final Configuration configuration) throws Exception {
    Config section = facet(ConfigurationFacet.class).readSection(configuration, CONFIG_KEY, Config.class);
    config = section != null ? section : new Config();
  }

  @Override
  protected void doStart() throws Exception {
    connectors.open(getRepository().getName(), config.httpPort, config.httpsPort);
  }

  @Override
  protected void doStop() throws Exception {
    connectors.close(getRepository().getName());
  }

  public boolean isPathEnabled() {
    return !Boolean.FALSE.equals(config.pathEnabled);
  }

  public boolean isForceBasicAuth() {
    return Boolean.TRUE.equals(config.forceBasicAuth);
  }
}
