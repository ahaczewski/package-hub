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
import org.sonatype.nexus.repository.group.GroupHandler;
import org.sonatype.nexus.repository.http.HttpHandlers;
import org.sonatype.nexus.repository.npm.internal.NpmFormat;
import org.sonatype.nexus.repository.npm.internal.NpmHandlers;
import org.sonatype.nexus.repository.npm.internal.NpmResponses;
import org.sonatype.nexus.repository.npm.internal.search.v1.NpmSearchGroupHandler;
import org.sonatype.nexus.repository.types.GroupType;
import org.sonatype.nexus.repository.view.ConfigurableViewFacet;
import org.sonatype.nexus.repository.view.Handler;
import org.sonatype.nexus.repository.view.Router;
import org.sonatype.nexus.repository.view.ViewFacet;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;
import static org.apache.http.HttpStatus.SC_METHOD_NOT_ALLOWED;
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
 * npm group repository recipe.
 *
 * @since 3.next
 */
@AvailabilityVersion(from = "1.0")
@Component
@Qualifier(NpmGroupRecipe.NAME)
public class NpmGroupRecipe
    extends NpmRecipeSupport
{
  public static final String NAME = "npm-group";

  /**
   * Groups are read-only: there is no member a write could be routed to unambiguously.
   */
  private static final Handler READ_ONLY = context -> NpmResponses.failureWithStatusPayload(SC_METHOD_NOT_ALLOWED,
      "Group repository " + context.getRepository().getName() + " is read-only, publish to a hosted member instead");

  private final Provider<NpmGroupFacet> groupFacet;

  private final GroupHandler standardGroupHandler;

  private final NpmGroupPackageHandler packageHandler;

  private final NpmGroupDistTagsHandler distTagsHandler;

  private final NpmSearchGroupHandler searchHandler;

  @Autowired
  public NpmGroupRecipe(
      @Qualifier(GroupType.NAME) final Type type,
      @Qualifier(NpmFormat.NAME) final Format format,
      final Provider<NpmGroupFacet> groupFacet,
      @Qualifier("default") final GroupHandler standardGroupHandler,
      final NpmGroupPackageHandler packageHandler,
      final NpmGroupDistTagsHandler distTagsHandler,
      final NpmSearchGroupHandler searchHandler)
  {
    super(type, format);
    this.groupFacet = requireNonNull(groupFacet);
    this.standardGroupHandler = requireNonNull(standardGroupHandler);
    this.packageHandler = requireNonNull(packageHandler);
    this.distTagsHandler = requireNonNull(distTagsHandler);
    this.searchHandler = requireNonNull(searchHandler);
  }

  @Override
  public void apply(@Nonnull final Repository repository) throws Exception {
    repository.attach(securityFacet.get());
    repository.attach(tokenFacet.get());
    repository.attach(configure(viewFacet.get()));
    repository.attach(contentFacet.get());
    repository.attach(groupFacet.get());
    repository.attach(searchFacet.get());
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
        .handler(searchHandler)
        .create());

    createCommonRoutes(builder);

    // GET /packageName (npm install)
    builder.route(packageMatcher(GET, HEAD)
        .handler(timingHandler)
        .handler(securityHandler)
        .handler(routingHandler)
        .handler(NpmHandlers.npmErrorHandler)
        .handler(conditionalRequestHandler)
        .handler(contentHeadersHandler)
        .handler(lastDownloadedHandler)
        .handler(packageHandler)
        .create());

    // GET /packageName/-/tarballName (npm install)
    builder.route(tarballMatcher(GET, HEAD)
        .handler(timingHandler)
        .handler(securityHandler)
        .handler(routingHandler)
        .handler(NpmHandlers.npmErrorHandler)
        .handler(handlerContributor)
        .handler(conditionalRequestHandler)
        .handler(standardGroupHandler)
        .create());

    // GET /-/package/packageName/dist-tags (npm dist-tag ls pkg)
    builder.route(distTagsMatcher(GET)
        .handler(timingHandler)
        .handler(securityHandler)
        .handler(routingHandler)
        .handler(NpmHandlers.npmErrorHandler)
        .handler(distTagsHandler)
        .create());

    // npm publish, unpublish, deprecate and dist-tag add/rm
    builder.route(packageMatcher(PUT, DELETE).handler(timingHandler).handler(READ_ONLY).create());
    builder.route(packageMatcherWithRevision(PUT).handler(timingHandler).handler(READ_ONLY).create());
    builder.route(packageMatcherWithRevision(DELETE).handler(timingHandler).handler(READ_ONLY).create());
    builder.route(tarballMatcher(DELETE).handler(timingHandler).handler(READ_ONLY).create());
    builder.route(tarballMatcherWithRevision(DELETE).handler(timingHandler).handler(READ_ONLY).create());
    builder.route(distTagsUpdateMatcher(PUT).handler(timingHandler).handler(READ_ONLY).create());
    builder.route(distTagsUpdateMatcher(DELETE).handler(timingHandler).handler(READ_ONLY).create());

    builder.defaultHandlers(HttpHandlers.notFound());

    facet.configure(builder.create());

    return facet;
  }
}
