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

import jakarta.inject.Provider;

import org.sonatype.nexus.common.upgrade.AvailabilityVersion;
import org.sonatype.nexus.repository.Format;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.Type;
import org.sonatype.nexus.repository.content.npm.INpmHostedFacet;
import org.sonatype.nexus.repository.http.HttpHandlers;
import org.sonatype.nexus.repository.npm.internal.NpmFormat;
import org.sonatype.nexus.repository.npm.internal.NpmHandlers;
import org.sonatype.nexus.repository.npm.internal.search.v1.NpmSearchFacetHosted;
import org.sonatype.nexus.repository.types.HostedType;
import org.sonatype.nexus.repository.view.ConfigurableViewFacet;
import org.sonatype.nexus.repository.view.Router;
import org.sonatype.nexus.repository.view.ViewFacet;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;
import static org.sonatype.nexus.repository.http.HttpMethods.DELETE;
import static org.sonatype.nexus.repository.http.HttpMethods.GET;
import static org.sonatype.nexus.repository.http.HttpMethods.HEAD;
import static org.sonatype.nexus.repository.http.HttpMethods.PUT;
import static org.sonatype.nexus.repository.npm.internal.NpmPaths.distTagsMatcher;
import static org.sonatype.nexus.repository.npm.internal.NpmPaths.distTagsUpdateMatcher;
import static org.sonatype.nexus.repository.npm.internal.NpmPaths.packageMatcher;
import static org.sonatype.nexus.repository.npm.internal.NpmPaths.packageMatcherWithRevision;
import static org.sonatype.nexus.repository.npm.internal.NpmPaths.searchV1Matcher;
import static org.sonatype.nexus.repository.npm.internal.NpmPaths.tarballMatcher;
import static org.sonatype.nexus.repository.npm.internal.NpmPaths.tarballMatcherWithRevision;

/**
 * npm hosted repository recipe.
 *
 * @since 3.28
 */
@AvailabilityVersion(from = "1.0")
@Component
@Qualifier(NpmHostedRecipe.NAME)
public class NpmHostedRecipe
    extends NpmRecipeSupport
{
  public static final String NAME = "npm-hosted";

  private final Provider<INpmHostedFacet> hostedFacet;

  private final Provider<NpmSearchFacetHosted> npmSearchFacet;

  private final Provider<NpmHostedMaintenanceFacet> maintenanceFacet;

  @Autowired
  public NpmHostedRecipe(
      @Qualifier(HostedType.NAME) final Type type,
      @Qualifier(NpmFormat.NAME) final Format format,
      final Provider<INpmHostedFacet> hostedFacet,
      final Provider<NpmSearchFacetHosted> npmSearchFacet,
      final Provider<NpmHostedMaintenanceFacet> maintenanceFacet)
  {
    super(type, format);
    this.hostedFacet = requireNonNull(hostedFacet);
    this.npmSearchFacet = requireNonNull(npmSearchFacet);
    this.maintenanceFacet = requireNonNull(maintenanceFacet);
  }

  @Override
  public void apply(final Repository repository) throws Exception {
    repository.attach(securityFacet.get());
    repository.attach(tokenFacet.get());
    repository.attach(configure(viewFacet.get()));
    repository.attach(searchFacet.get());
    repository.attach(hostedFacet.get());
    repository.attach(npmSearchFacet.get());
    repository.attach(contentFacet.get());
    repository.attach(maintenanceFacet.get());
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
        .handler(partialFetchHandler)
        .handler(conditionalRequestHandler)
        .handler(contentHeadersHandler)
        .handler(NpmHandlers.searchV1)
        .create());

    createCommonRoutes(builder);

    // GET /packageName (npm install)
    builder.route(packageMatcher(GET, HEAD)
        .handler(timingHandler)
        .handler(securityHandler)
        .handler(NpmHandlers.npmErrorHandler)
        .handler(conditionalRequestHandler)
        .handler(contentHeadersHandler)
        .handler(lastDownloadedHandler)
        .handler(NpmHandlers.getPackage)
        .create());

    // PUT /packageName (npm publish + npm deprecate)
    builder.route(packageMatcher(PUT)
        .handler(timingHandler)
        .handler(securityHandler)
        .handler(NpmHandlers.npmErrorHandler)
        .handler(handlerContributor)
        .handler(conditionalRequestHandler)
        .handler(contentHeadersHandler)
        .handler(NpmHandlers.putPackage)
        .create());

    // PUT /packageName/-rev/revision (npm unpublish)
    builder.route(packageMatcherWithRevision(PUT)
        .handler(timingHandler)
        .handler(securityHandler)
        .handler(NpmHandlers.npmErrorHandler)
        .handler(handlerContributor)
        .handler(conditionalRequestHandler)
        .handler(contentHeadersHandler)
        .handler(NpmHandlers.putPackage)
        .create());

    // DELETE /packageName (npm unpublish of the last version, npm 1.x)
    builder.route(packageMatcher(DELETE)
        .handler(timingHandler)
        .handler(securityHandler)
        .handler(NpmHandlers.npmErrorHandler)
        .handler(conditionalRequestHandler)
        .handler(contentHeadersHandler)
        .handler(NpmHandlers.deletePackage)
        .create());

    // DELETE /packageName/-rev/revision (npm unpublish of the last version)
    builder.route(packageMatcherWithRevision(DELETE)
        .handler(timingHandler)
        .handler(securityHandler)
        .handler(NpmHandlers.npmErrorHandler)
        .handler(conditionalRequestHandler)
        .handler(contentHeadersHandler)
        .handler(NpmHandlers.deletePackage)
        .create());

    // GET /packageName/-/tarballName (npm install)
    builder.route(tarballMatcher(GET, HEAD)
        .handler(timingHandler)
        .handler(securityHandler)
        .handler(NpmHandlers.npmErrorHandler)
        .handler(handlerContributor)
        .handler(partialFetchHandler)
        .handler(conditionalRequestHandler)
        .handler(contentHeadersHandler)
        .handler(lastDownloadedHandler)
        .handler(NpmHandlers.getTarball)
        .create());

    // DELETE /packageName/-/tarballName (npm unpublish while other versions remain)
    builder.route(tarballMatcher(DELETE)
        .handler(timingHandler)
        .handler(securityHandler)
        .handler(NpmHandlers.npmErrorHandler)
        .handler(conditionalRequestHandler)
        .handler(contentHeadersHandler)
        .handler(NpmHandlers.deleteTarball)
        .create());

    // DELETE /packageName/-/tarballName/-rev/revision (npm unpublish while other versions remain)
    builder.route(tarballMatcherWithRevision(DELETE)
        .handler(timingHandler)
        .handler(securityHandler)
        .handler(NpmHandlers.npmErrorHandler)
        .handler(conditionalRequestHandler)
        .handler(contentHeadersHandler)
        .handler(NpmHandlers.deleteTarball)
        .create());

    // GET /-/package/packageName/dist-tags (npm dist-tag ls pkg)
    builder.route(distTagsMatcher(GET)
        .handler(timingHandler)
        .handler(securityHandler)
        .handler(NpmHandlers.npmErrorHandler)
        .handler(NpmHandlers.getDistTags)
        .create());

    // PUT /-/package/packageName/dist-tags/tag (npm dist-tag add pkg@version tag)
    builder.route(distTagsUpdateMatcher(PUT)
        .handler(timingHandler)
        .handler(securityHandler)
        .handler(NpmHandlers.npmErrorHandler)
        .handler(NpmHandlers.putDistTags)
        .create());

    // DELETE /-/package/packageName/dist-tags/tag (npm dist-tag rm pkg tag)
    builder.route(distTagsUpdateMatcher(DELETE)
        .handler(timingHandler)
        .handler(securityHandler)
        .handler(NpmHandlers.npmErrorHandler)
        .handler(NpmHandlers.deleteDistTags)
        .create());

    builder.defaultHandlers(HttpHandlers.notFound());

    facet.configure(builder.create());

    return facet;
  }
}
