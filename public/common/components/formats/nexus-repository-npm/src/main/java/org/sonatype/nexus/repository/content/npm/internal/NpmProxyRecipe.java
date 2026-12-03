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
package org.sonatype.nexus.repository.content.npm.internal;

import javax.annotation.Nonnull;

import jakarta.inject.Provider;

import org.sonatype.nexus.common.upgrade.AvailabilityVersion;
import org.sonatype.nexus.repository.Format;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.Type;
import org.sonatype.nexus.repository.cache.NegativeCacheFacet;
import org.sonatype.nexus.repository.content.maintenance.LastAssetMaintenanceFacet;
import org.sonatype.nexus.repository.http.HttpHandlers;
import org.sonatype.nexus.repository.httpclient.HttpClientFacet;
import org.sonatype.nexus.repository.npm.internal.NpmFormat;
import org.sonatype.nexus.repository.npm.internal.NpmHandlers;
import org.sonatype.nexus.repository.npm.internal.NpmNegativeCacheHandler;
import org.sonatype.nexus.repository.npm.internal.NpmProxyCacheInvalidatorFacetImpl;
import org.sonatype.nexus.repository.npm.internal.NpmProxyFacet.ProxyTarget;
import org.sonatype.nexus.repository.npm.internal.NpmProxyHandler;
import org.sonatype.nexus.repository.npm.internal.search.v1.NpmSearchFacetProxy;
import org.sonatype.nexus.repository.purge.PurgeUnusedFacet;
import org.sonatype.nexus.repository.types.ProxyType;
import org.sonatype.nexus.repository.view.ConfigurableViewFacet;
import org.sonatype.nexus.repository.view.Handler;
import org.sonatype.nexus.repository.view.Router;
import org.sonatype.nexus.repository.view.ViewFacet;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;
import static org.sonatype.nexus.repository.http.HttpMethods.GET;
import static org.sonatype.nexus.repository.http.HttpMethods.HEAD;
import static org.sonatype.nexus.repository.npm.internal.NpmPaths.distTagsMatcher;
import static org.sonatype.nexus.repository.npm.internal.NpmPaths.packageMatcher;
import static org.sonatype.nexus.repository.npm.internal.NpmPaths.searchV1Matcher;
import static org.sonatype.nexus.repository.npm.internal.NpmPaths.tarballMatcher;
import static org.sonatype.nexus.repository.npm.internal.NpmProxyFacet.ProxyTarget.DIST_TAGS;
import static org.sonatype.nexus.repository.npm.internal.NpmProxyFacet.ProxyTarget.PACKAGE;
import static org.sonatype.nexus.repository.npm.internal.NpmProxyFacet.ProxyTarget.SEARCH_V1_RESULTS;
import static org.sonatype.nexus.repository.npm.internal.NpmProxyFacet.ProxyTarget.TARBALL;

/**
 * npm proxy repository recipe.
 *
 * @since 3.28
 */
@AvailabilityVersion(from = "1.0")
@Component
@Qualifier(NpmProxyRecipe.NAME)
public class NpmProxyRecipe
    extends NpmRecipeSupport
{
  public static final String NAME = "npm-proxy";

  private final Provider<HttpClientFacet> httpClientFacet;

  private final Provider<NegativeCacheFacet> negativeCacheFacet;

  private final Provider<NpmContentProxyFacet> proxyFacet;

  private final Provider<NpmSearchFacetProxy> npmSearchFacet;

  private final Provider<PurgeUnusedFacet> purgeUnusedFacet;

  private final Provider<NpmProxyCacheInvalidatorFacetImpl> npmProxyCacheInvalidatorFacet;

  private final Provider<LastAssetMaintenanceFacet> maintenanceFacet;

  private final NpmNegativeCacheHandler negativeCacheHandler;

  private final NpmProxyHandler proxyHandler;

  @Autowired
  public NpmProxyRecipe(
      @Qualifier(ProxyType.NAME) final Type type,
      @Qualifier(NpmFormat.NAME) final Format format,
      final Provider<HttpClientFacet> httpClientFacet,
      final Provider<NegativeCacheFacet> negativeCacheFacet,
      final Provider<NpmContentProxyFacet> proxyFacet,
      final Provider<NpmSearchFacetProxy> npmSearchFacet,
      final Provider<PurgeUnusedFacet> purgeUnusedFacet,
      final Provider<NpmProxyCacheInvalidatorFacetImpl> npmProxyCacheInvalidatorFacet,
      final Provider<LastAssetMaintenanceFacet> maintenanceFacet,
      final NpmNegativeCacheHandler negativeCacheHandler,
      final NpmProxyHandler proxyHandler)
  {
    super(type, format);
    this.httpClientFacet = requireNonNull(httpClientFacet);
    this.negativeCacheFacet = requireNonNull(negativeCacheFacet);
    this.proxyFacet = requireNonNull(proxyFacet);
    this.npmSearchFacet = requireNonNull(npmSearchFacet);
    this.purgeUnusedFacet = requireNonNull(purgeUnusedFacet);
    this.npmProxyCacheInvalidatorFacet = requireNonNull(npmProxyCacheInvalidatorFacet);
    this.maintenanceFacet = requireNonNull(maintenanceFacet);
    this.negativeCacheHandler = requireNonNull(negativeCacheHandler);
    this.proxyHandler = requireNonNull(proxyHandler);
  }

  @Override
  public void apply(@Nonnull final Repository repository) throws Exception {
    repository.attach(securityFacet.get());
    repository.attach(tokenFacet.get());
    repository.attach(configure(viewFacet.get()));
    repository.attach(httpClientFacet.get());
    repository.attach(negativeCacheFacet.get());
    repository.attach(contentFacet.get());
    repository.attach(proxyFacet.get());
    repository.attach(searchFacet.get());
    repository.attach(npmSearchFacet.get());
    repository.attach(maintenanceFacet.get());
    repository.attach(purgeUnusedFacet.get());
    repository.attach(npmProxyCacheInvalidatorFacet.get());
    repository.attach(browseFacet.get());
  }

  private ViewFacet configure(final ConfigurableViewFacet facet) {
    Router.Builder builder = new Router.Builder();

    addBrowseUnsupportedRoute(builder);

    // GET /-/v1/search (npm search)
    builder.route(searchV1Matcher()
        .handler(timingHandler)
        .handler(securityHandler)
        .handler(NpmHandlers.npmErrorHandler)
        .handler(negativeCacheHandler)
        .handler(partialFetchHandler)
        .handler(conditionalRequestHandler)
        .handler(contentHeadersHandler)
        .handler(proxyTargetHandler(SEARCH_V1_RESULTS))
        .handler(NpmHandlers.searchV1)
        .create());

    createCommonRoutes(builder);

    // GET /packageName (npm install)
    builder.route(packageMatcher(GET, HEAD)
        .handler(timingHandler)
        .handler(securityHandler)
        .handler(routingHandler)
        .handler(NpmHandlers.npmErrorHandler)
        .handler(negativeCacheHandler)
        .handler(partialFetchHandler)
        .handler(conditionalRequestHandler)
        .handler(contentHeadersHandler)
        .handler(proxyTargetHandler(PACKAGE))
        .handler(lastDownloadedHandler)
        .handler(proxyHandler)
        .create());

    // GET /packageName/-/tarballName (npm install)
    builder.route(tarballMatcher(GET, HEAD)
        .handler(timingHandler)
        .handler(securityHandler)
        .handler(routingHandler)
        .handler(NpmHandlers.npmErrorHandler)
        .handler(handlerContributor)
        .handler(negativeCacheHandler)
        .handler(partialFetchHandler)
        .handler(conditionalRequestHandler)
        .handler(contentHeadersHandler)
        .handler(proxyTargetHandler(TARBALL))
        .handler(lastDownloadedHandler)
        .handler(proxyHandler)
        .create());

    // GET /-/package/packageName/dist-tags
    builder.route(distTagsMatcher(GET)
        .handler(timingHandler)
        .handler(securityHandler)
        .handler(routingHandler)
        .handler(NpmHandlers.npmErrorHandler)
        .handler(handlerContributor)
        .handler(contentHeadersHandler)
        .handler(proxyTargetHandler(DIST_TAGS))
        .handler(proxyHandler)
        .create());

    builder.defaultHandlers(HttpHandlers.notFound());

    facet.configure(builder.create());

    return facet;
  }

  static Handler proxyTargetHandler(final ProxyTarget value) {
    return context -> {
      context.getAttributes().set(ProxyTarget.class, value);
      return context.proceed();
    };
  }
}
