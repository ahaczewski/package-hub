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

import org.sonatype.nexus.repository.Format;
import org.sonatype.nexus.repository.RecipeSupport;
import org.sonatype.nexus.repository.Type;
import org.sonatype.nexus.repository.content.browse.BrowseFacet;
import org.sonatype.nexus.repository.content.npm.NpmContentFacet;
import org.sonatype.nexus.repository.content.search.SearchFacet;
import org.sonatype.nexus.repository.http.PartialFetchHandler;
import org.sonatype.nexus.repository.npm.internal.NpmHandlers;
import org.sonatype.nexus.repository.npm.internal.NpmPingHandler;
import org.sonatype.nexus.repository.npm.internal.NpmResponses;
import org.sonatype.nexus.repository.npm.internal.NpmSecurityFacet;
import org.sonatype.nexus.repository.npm.internal.NpmTokenFacet;
import org.sonatype.nexus.repository.npm.internal.NpmWhoamiHandler;
import org.sonatype.nexus.repository.routing.RoutingRuleHandler;
import org.sonatype.nexus.repository.security.SecurityHandler;
import org.sonatype.nexus.repository.view.ConfigurableViewFacet;
import org.sonatype.nexus.repository.view.Router;
import org.sonatype.nexus.repository.view.handlers.ConditionalRequestHandler;
import org.sonatype.nexus.repository.view.handlers.ContentHeadersHandler;
import org.sonatype.nexus.repository.view.handlers.ExceptionHandler;
import org.sonatype.nexus.repository.view.handlers.HandlerContributor;
import org.sonatype.nexus.repository.view.handlers.LastDownloadedHandler;
import org.sonatype.nexus.repository.view.handlers.TimingHandler;

import org.springframework.beans.factory.annotation.Autowired;

import static java.util.Objects.requireNonNull;
import static org.apache.http.HttpStatus.SC_NOT_IMPLEMENTED;
import static org.sonatype.nexus.repository.http.HttpMethods.DELETE;
import static org.sonatype.nexus.repository.http.HttpMethods.PUT;
import static org.sonatype.nexus.repository.npm.internal.NpmPaths.auditMatcher;
import static org.sonatype.nexus.repository.npm.internal.NpmPaths.pingMatcher;
import static org.sonatype.nexus.repository.npm.internal.NpmPaths.tokenMatcher;
import static org.sonatype.nexus.repository.npm.internal.NpmPaths.userMatcher;
import static org.sonatype.nexus.repository.npm.internal.NpmPaths.whoamiMatcher;

/**
 * Common wiring for the npm recipes.
 *
 * @since 3.28
 */
abstract class NpmRecipeSupport
    extends RecipeSupport
{
  protected Provider<NpmSecurityFacet> securityFacet;

  protected Provider<ConfigurableViewFacet> viewFacet;

  protected Provider<NpmContentFacet> contentFacet;

  protected Provider<SearchFacet> searchFacet;

  protected Provider<BrowseFacet> browseFacet;

  protected Provider<NpmTokenFacet> tokenFacet;

  protected ExceptionHandler exceptionHandler;

  protected TimingHandler timingHandler;

  protected SecurityHandler securityHandler;

  protected PartialFetchHandler partialFetchHandler;

  protected ConditionalRequestHandler conditionalRequestHandler;

  protected ContentHeadersHandler contentHeadersHandler;

  protected LastDownloadedHandler lastDownloadedHandler;

  protected HandlerContributor handlerContributor;

  protected RoutingRuleHandler routingHandler;

  protected NpmWhoamiHandler whoamiHandler;

  protected NpmPingHandler pingHandler;

  protected NpmRecipeSupport(final Type type, final Format format) {
    super(type, format);
  }

  @Autowired
  public final void setDependencies(
      final Provider<NpmSecurityFacet> securityFacet,
      final Provider<ConfigurableViewFacet> viewFacet,
      final Provider<NpmContentFacet> contentFacet,
      final Provider<SearchFacet> searchFacet,
      final Provider<BrowseFacet> browseFacet,
      final Provider<NpmTokenFacet> tokenFacet,
      final ExceptionHandler exceptionHandler,
      final TimingHandler timingHandler,
      final SecurityHandler securityHandler,
      final PartialFetchHandler partialFetchHandler,
      final ConditionalRequestHandler conditionalRequestHandler,
      final ContentHeadersHandler contentHeadersHandler,
      final LastDownloadedHandler lastDownloadedHandler,
      final HandlerContributor handlerContributor,
      final RoutingRuleHandler routingHandler,
      final NpmWhoamiHandler whoamiHandler,
      final NpmPingHandler pingHandler)
  {
    this.securityFacet = requireNonNull(securityFacet);
    this.viewFacet = requireNonNull(viewFacet);
    this.contentFacet = requireNonNull(contentFacet);
    this.searchFacet = requireNonNull(searchFacet);
    this.browseFacet = requireNonNull(browseFacet);
    this.tokenFacet = requireNonNull(tokenFacet);
    this.exceptionHandler = requireNonNull(exceptionHandler);
    this.timingHandler = requireNonNull(timingHandler);
    this.securityHandler = requireNonNull(securityHandler);
    this.partialFetchHandler = requireNonNull(partialFetchHandler);
    this.conditionalRequestHandler = requireNonNull(conditionalRequestHandler);
    this.contentHeadersHandler = requireNonNull(contentHeadersHandler);
    this.lastDownloadedHandler = requireNonNull(lastDownloadedHandler);
    this.handlerContributor = requireNonNull(handlerContributor);
    this.routingHandler = requireNonNull(routingHandler);
    this.whoamiHandler = requireNonNull(whoamiHandler);
    this.pingHandler = requireNonNull(pingHandler);
  }

  /**
   * Adds the routes every npm repository serves: {@code npm whoami}, {@code npm ping}, and the token routes of
   * {@code npm login} and {@code npm logout}.
   */
  void createCommonRoutes(final Router.Builder builder) {
    builder.route(whoamiMatcher()
        .handler(timingHandler)
        .handler(whoamiHandler)
        .create());

    builder.route(pingMatcher()
        .handler(timingHandler)
        .handler(pingHandler)
        .create());

    // PUT /-/user/org.couchdb.user:userName (npm login); anonymous, as this is how a client gets its token
    builder.route(userMatcher(PUT)
        .handler(timingHandler)
        .handler(NpmHandlers.npmErrorHandler)
        .handler(NpmHandlers.createToken)
        .create());

    // POST /-/npm/v1/security/... (npm audit): vulnerability data is a remote commercial service, not offered here
    builder.route(auditMatcher()
        .handler(timingHandler)
        .handler(context -> NpmResponses.failureWithStatusPayload(SC_NOT_IMPLEMENTED,
            "npm audit is not supported by this registry"))
        .create());

    // DELETE /-/user/token/{token} (npm logout); only deletes the caller's own token, so it needs no privilege
    builder.route(tokenMatcher(DELETE)
        .handler(timingHandler)
        .handler(NpmHandlers.npmErrorHandler)
        .handler(NpmHandlers.deleteToken)
        .create());
  }
}
