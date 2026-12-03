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

import jakarta.inject.Provider;

import org.sonatype.nexus.repository.Format;
import org.sonatype.nexus.repository.RecipeSupport;
import org.sonatype.nexus.repository.Type;
import org.sonatype.nexus.repository.content.browse.BrowseFacet;
import org.sonatype.nexus.repository.content.search.SearchFacet;
import org.sonatype.nexus.repository.http.PartialFetchHandler;
import org.sonatype.nexus.repository.pypi.AssetKind;
import org.sonatype.nexus.repository.pypi.datastore.PypiContentFacet;
import org.sonatype.nexus.repository.content.maintenance.LastAssetMaintenanceFacet;
import org.sonatype.nexus.repository.pypi.internal.PyPiSecurityFacet;
import org.sonatype.nexus.repository.routing.RoutingRuleHandler;
import org.sonatype.nexus.repository.security.SecurityHandler;
import org.sonatype.nexus.repository.view.ConfigurableViewFacet;
import org.sonatype.nexus.repository.view.Handler;
import org.sonatype.nexus.repository.view.Response;
import org.sonatype.nexus.repository.view.Route.Builder;
import org.sonatype.nexus.repository.view.Status;
import org.sonatype.nexus.repository.view.handlers.ConditionalRequestHandler;
import org.sonatype.nexus.repository.view.handlers.ContentHeadersHandler;
import org.sonatype.nexus.repository.view.handlers.ExceptionHandler;
import org.sonatype.nexus.repository.view.handlers.HandlerContributor;
import org.sonatype.nexus.repository.view.handlers.LastDownloadedHandler;
import org.sonatype.nexus.repository.view.handlers.TimingHandler;
import org.sonatype.nexus.repository.view.matchers.ActionMatcher;
import org.sonatype.nexus.repository.view.matchers.token.TokenMatcher;

import org.springframework.beans.factory.annotation.Autowired;

import static java.util.Objects.requireNonNull;
import static org.sonatype.nexus.repository.http.HttpMethods.GET;
import static org.sonatype.nexus.repository.http.HttpMethods.HEAD;
import static org.sonatype.nexus.repository.http.HttpMethods.POST;
import static org.sonatype.nexus.repository.view.matchers.logic.LogicMatchers.and;
import static com.google.common.net.HttpHeaders.LOCATION;
import static org.apache.http.HttpStatus.SC_MOVED_PERMANENTLY;

/**
 * PyPI repository support.
 *
 * @since 3.29
 */
public abstract class PyPiRecipeSupport
    extends RecipeSupport
{
  // PEP 503: "the only valid characters in a name are the ASCII alphabet, ASCII numbers, ., -, and _"
  private static final String NAME_TOKEN = "{name:[0-9a-zA-Z._-]+}";

  protected Provider<BrowseFacet> browseFacet;

  protected Provider<PypiContentFacet> contentFacet;

  protected Provider<PyPiSecurityFacet> securityFacet;

  protected Provider<ConfigurableViewFacet> viewFacet;

  protected Provider<SearchFacet> searchFacet;

  protected Provider<LastAssetMaintenanceFacet> lastAssetMaintenanceFacet;

  protected ExceptionHandler exceptionHandler;

  protected TimingHandler timingHandler;

  protected RoutingRuleHandler routingHandler;

  protected SecurityHandler securityHandler;

  protected PartialFetchHandler partialFetchHandler;

  protected ConditionalRequestHandler conditionalRequestHandler;

  protected ContentHeadersHandler contentHeadersHandler;

  protected HandlerContributor handlerContributor;

  protected LastDownloadedHandler lastDownloadedHandler;

  protected PyPiRecipeSupport(final Type type, final Format format) {
    super(type, format);
  }

  @Autowired
  public final void setDependencies(
      final Provider<BrowseFacet> browseFacet,
      final Provider<PypiContentFacet> contentFacet,
      final Provider<PyPiSecurityFacet> securityFacet,
      final Provider<ConfigurableViewFacet> viewFacet,
      final Provider<SearchFacet> searchFacet,
      final Provider<LastAssetMaintenanceFacet> lastAssetMaintenanceFacet,
      final ExceptionHandler exceptionHandler,
      final TimingHandler timingHandler,
      final RoutingRuleHandler routingHandler,
      final SecurityHandler securityHandler,
      final PartialFetchHandler partialFetchHandler,
      final ConditionalRequestHandler conditionalRequestHandler,
      final ContentHeadersHandler contentHeadersHandler,
      final HandlerContributor handlerContributor,
      final LastDownloadedHandler lastDownloadedHandler)
  {
    this.browseFacet = requireNonNull(browseFacet);
    this.contentFacet = requireNonNull(contentFacet);
    this.securityFacet = requireNonNull(securityFacet);
    this.viewFacet = requireNonNull(viewFacet);
    this.searchFacet = requireNonNull(searchFacet);
    this.lastAssetMaintenanceFacet = requireNonNull(lastAssetMaintenanceFacet);
    this.exceptionHandler = requireNonNull(exceptionHandler);
    this.timingHandler = requireNonNull(timingHandler);
    this.routingHandler = requireNonNull(routingHandler);
    this.securityHandler = requireNonNull(securityHandler);
    this.partialFetchHandler = requireNonNull(partialFetchHandler);
    this.conditionalRequestHandler = requireNonNull(conditionalRequestHandler);
    this.contentHeadersHandler = requireNonNull(contentHeadersHandler);
    this.handlerContributor = requireNonNull(handlerContributor);
    this.lastDownloadedHandler = requireNonNull(lastDownloadedHandler);
  }

  /**
   * Returns a handler that records the {@link AssetKind} of the matched route in the context.
   */
  static Handler assetKindHandler(final AssetKind assetKind) {
    return context -> {
      context.getAttributes().set(AssetKind.class, assetKind);
      return context.proceed();
    };
  }

  /**
   * Matcher for a project's simple index, by (possibly unnormalized) project name.
   */
  static Builder indexMatcher() {
    return new Builder().matcher(
        and(
            new ActionMatcher(GET, HEAD),
            new TokenMatcher("/simple/" + NAME_TOKEN + "/")
        ));
  }

  /**
   * Matcher for a project page requested without its trailing slash, see {@link #INDEX_REDIRECT}.
   */
  static Builder unslashedIndexMatcher() {
    return new Builder().matcher(
        and(
            new ActionMatcher(GET, HEAD),
            new TokenMatcher("/simple/" + NAME_TOKEN)
        ));
  }

  /**
   * Redirects to the slashed project page URL, as PEP 503 asks, so relative links on the page resolve.
   */
  static final Handler INDEX_REDIRECT = context -> {
    String path = context.getRequest().getPath();
    return new Response.Builder()
        .status(Status.success(SC_MOVED_PERMANENTLY))
        .header(LOCATION, path.substring(path.lastIndexOf('/') + 1) + "/")
        .build();
  };

  /**
   * Matcher for the root simple index.
   */
  static Builder rootIndexMatcher() {
    return new Builder().matcher(
        and(
            new ActionMatcher(GET, HEAD),
            new TokenMatcher("/simple/")
        ));
  }

  /**
   * Matcher for package files.
   */
  static Builder packagesMatcher() {
    return new Builder().matcher(
        and(
            new ActionMatcher(GET, HEAD),
            new TokenMatcher("{path:\\/packages\\/[^/].+\\/[^/]+\\/[^/]+}")
        ));
  }

  /**
   * Matcher for the legacy upload API used by twine and uv.
   */
  static Builder baseMatcher() {
    return new Builder().matcher(
        and(
            new ActionMatcher(POST),
            new TokenMatcher("/")
        ));
  }
}
