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

import org.sonatype.nexus.repository.Format;
import org.sonatype.nexus.repository.RecipeSupport;
import org.sonatype.nexus.repository.Type;
import org.sonatype.nexus.repository.content.browse.BrowseFacet;
import org.sonatype.nexus.repository.content.maintenance.SingleAssetMaintenanceFacet;
import org.sonatype.nexus.repository.content.search.SearchFacet;
import org.sonatype.nexus.repository.http.PartialFetchHandler;
import org.sonatype.nexus.repository.security.SecurityHandler;
import org.sonatype.nexus.repository.view.ConfigurableViewFacet;
import org.sonatype.nexus.repository.view.Route;
import org.sonatype.nexus.repository.view.Router;
import org.sonatype.nexus.repository.view.ViewFacet;
import org.sonatype.nexus.repository.view.handlers.ConditionalRequestHandler;
import org.sonatype.nexus.repository.view.handlers.ContentHeadersHandler;
import org.sonatype.nexus.repository.view.handlers.ExceptionHandler;
import org.sonatype.nexus.repository.view.handlers.HandlerContributor;
import org.sonatype.nexus.repository.view.handlers.LastDownloadedHandler;
import org.sonatype.nexus.repository.view.handlers.TimingHandler;
import org.sonatype.nexus.repository.view.matchers.RegexMatcher;

import org.springframework.beans.factory.annotation.Autowired;

import static java.util.Objects.requireNonNull;
import static org.sonatype.nexus.repository.http.HttpHandlers.notFound;

/**
 * Common facets and handler chain of the docker recipes. All registry paths share one route; the format handler
 * dispatches on the parsed path.
 */
public abstract class DockerRecipeSupport
    extends RecipeSupport
{
  protected Provider<DockerSecurityFacet> securityFacet;

  protected Provider<ConfigurableViewFacet> viewFacet;

  protected Provider<DockerContentFacet> contentFacet;

  protected Provider<SingleAssetMaintenanceFacet> maintenanceFacet;

  protected Provider<SearchFacet> searchFacet;

  protected Provider<BrowseFacet> browseFacet;

  protected Provider<DockerConnectorFacet> connectorFacet;

  private TimingHandler timingHandler;

  private SecurityHandler securityHandler;

  private ExceptionHandler exceptionHandler;

  private HandlerContributor handlerContributor;

  private ConditionalRequestHandler conditionalRequestHandler;

  private PartialFetchHandler partialFetchHandler;

  private ContentHeadersHandler contentHeadersHandler;

  private LastDownloadedHandler lastDownloadedHandler;

  protected DockerRecipeSupport(final Type type, final Format format) {
    super(type, format);
  }

  @Autowired
  public final void setDependencies(
      final Provider<DockerSecurityFacet> securityFacet,
      final Provider<ConfigurableViewFacet> viewFacet,
      final Provider<DockerContentFacet> contentFacet,
      final Provider<SingleAssetMaintenanceFacet> maintenanceFacet,
      final Provider<SearchFacet> searchFacet,
      final Provider<BrowseFacet> browseFacet,
      final Provider<DockerConnectorFacet> connectorFacet,
      final TimingHandler timingHandler,
      final SecurityHandler securityHandler,
      final ExceptionHandler exceptionHandler,
      final HandlerContributor handlerContributor,
      final ConditionalRequestHandler conditionalRequestHandler,
      final PartialFetchHandler partialFetchHandler,
      final ContentHeadersHandler contentHeadersHandler,
      final LastDownloadedHandler lastDownloadedHandler)
  {
    this.securityFacet = requireNonNull(securityFacet);
    this.viewFacet = requireNonNull(viewFacet);
    this.contentFacet = requireNonNull(contentFacet);
    this.maintenanceFacet = requireNonNull(maintenanceFacet);
    this.searchFacet = requireNonNull(searchFacet);
    this.browseFacet = requireNonNull(browseFacet);
    this.connectorFacet = requireNonNull(connectorFacet);
    this.timingHandler = requireNonNull(timingHandler);
    this.securityHandler = requireNonNull(securityHandler);
    this.exceptionHandler = requireNonNull(exceptionHandler);
    this.handlerContributor = requireNonNull(handlerContributor);
    this.conditionalRequestHandler = requireNonNull(conditionalRequestHandler);
    this.partialFetchHandler = requireNonNull(partialFetchHandler);
    this.contentHeadersHandler = requireNonNull(contentHeadersHandler);
    this.lastDownloadedHandler = requireNonNull(lastDownloadedHandler);
  }

  /**
   * The route all registry paths take, up to the format handlers the recipe appends.
   */
  protected Route.Builder route() {
    return new Route.Builder()
        .matcher(new RegexMatcher("/v2(/.*)?"))
        .handler(timingHandler)
        .handler(securityHandler)
        .handler(exceptionHandler)
        .handler(handlerContributor)
        .handler(conditionalRequestHandler)
        .handler(partialFetchHandler)
        .handler(contentHeadersHandler)
        .handler(lastDownloadedHandler);
  }

  protected ViewFacet configure(final ConfigurableViewFacet facet, final Route.Builder route) {
    Router.Builder builder = new Router.Builder();
    builder.route(route.create());
    builder.defaultHandlers(notFound());
    facet.configure(builder.create());
    return facet;
  }
}
