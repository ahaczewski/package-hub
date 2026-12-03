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

import jakarta.inject.Provider;
import javax.annotation.Nonnull;

import org.sonatype.nexus.common.upgrade.AvailabilityVersion;
import org.sonatype.nexus.repository.Format;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.Type;
import org.sonatype.nexus.repository.cache.NegativeCacheFacet;
import org.sonatype.nexus.repository.cache.NegativeCacheHandler;
import org.sonatype.nexus.repository.docker.DockerFormat;
import org.sonatype.nexus.repository.httpclient.HttpClientFacet;
import org.sonatype.nexus.repository.purge.PurgeUnusedFacet;
import org.sonatype.nexus.repository.routing.RoutingRuleHandler;
import org.sonatype.nexus.repository.types.ProxyType;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

@AvailabilityVersion(from = "1.0")
@Component
@Qualifier(DockerProxyRecipe.NAME)
public class DockerProxyRecipe
    extends DockerRecipeSupport
{
  public static final String NAME = "docker-proxy";

  private final Provider<HttpClientFacet> httpClientFacet;

  private final Provider<NegativeCacheFacet> negativeCacheFacet;

  private final Provider<DockerProxyFacet> proxyFacet;

  private final Provider<PurgeUnusedFacet> purgeUnusedFacet;

  private final RoutingRuleHandler routingRuleHandler;

  private final NegativeCacheHandler negativeCacheHandler;

  private final DockerProxyHandler proxyHandler;

  @Autowired
  public DockerProxyRecipe(
      @Qualifier(ProxyType.NAME) final Type type,
      @Qualifier(DockerFormat.NAME) final Format format,
      final Provider<HttpClientFacet> httpClientFacet,
      final Provider<NegativeCacheFacet> negativeCacheFacet,
      final Provider<DockerProxyFacet> proxyFacet,
      final Provider<PurgeUnusedFacet> purgeUnusedFacet,
      final RoutingRuleHandler routingRuleHandler,
      final NegativeCacheHandler negativeCacheHandler,
      final DockerProxyHandler proxyHandler)
  {
    super(type, format);
    this.httpClientFacet = requireNonNull(httpClientFacet);
    this.negativeCacheFacet = requireNonNull(negativeCacheFacet);
    this.proxyFacet = requireNonNull(proxyFacet);
    this.purgeUnusedFacet = requireNonNull(purgeUnusedFacet);
    this.routingRuleHandler = requireNonNull(routingRuleHandler);
    this.negativeCacheHandler = requireNonNull(negativeCacheHandler);
    this.proxyHandler = requireNonNull(proxyHandler);
  }

  @Override
  public void apply(@Nonnull final Repository repository) throws Exception {
    repository.attach(contentFacet.get());
    repository.attach(securityFacet.get());
    repository.attach(configure(viewFacet.get(),
        route().handler(routingRuleHandler).handler(negativeCacheHandler).handler(proxyHandler)));
    repository.attach(httpClientFacet.get());
    repository.attach(negativeCacheFacet.get());
    repository.attach(proxyFacet.get());
    repository.attach(maintenanceFacet.get());
    repository.attach(searchFacet.get());
    repository.attach(browseFacet.get());
    repository.attach(purgeUnusedFacet.get());
    repository.attach(connectorFacet.get());
  }
}
