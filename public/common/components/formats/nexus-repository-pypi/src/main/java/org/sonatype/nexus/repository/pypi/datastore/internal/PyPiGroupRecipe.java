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

import javax.annotation.Nonnull;

import jakarta.inject.Provider;

import org.sonatype.nexus.common.upgrade.AvailabilityVersion;
import org.sonatype.nexus.repository.Format;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.Type;
import org.sonatype.nexus.repository.group.GroupHandler;
import org.sonatype.nexus.repository.http.HttpHandlers;
import org.sonatype.nexus.repository.pypi.AssetKind;
import org.sonatype.nexus.repository.pypi.PyPiFormat;
import org.sonatype.nexus.repository.types.GroupType;
import org.sonatype.nexus.repository.view.ConfigurableViewFacet;
import org.sonatype.nexus.repository.view.Router;
import org.sonatype.nexus.repository.view.ViewFacet;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * PyPI group repository recipe.
 *
 * @since 3.29
 */
@AvailabilityVersion(from = "1.0")
@Component
@Qualifier(PyPiGroupRecipe.NAME)
public class PyPiGroupRecipe
    extends PyPiRecipeSupport
{
  public static final String NAME = "pypi-group";

  private final Provider<PyPiGroupFacet> groupFacet;

  private final GroupHandler standardGroupHandler;

  private final PyPiIndexGroupHandler indexGroupHandler;

  @Autowired
  public PyPiGroupRecipe(
      @Qualifier(GroupType.NAME) final Type type,
      @Qualifier(PyPiFormat.NAME) final Format format,
      final Provider<PyPiGroupFacet> groupFacet,
      @Qualifier("default") final GroupHandler standardGroupHandler,
      final PyPiIndexGroupHandler indexGroupHandler)
  {
    super(type, format);
    this.groupFacet = requireNonNull(groupFacet);
    this.standardGroupHandler = requireNonNull(standardGroupHandler);
    this.indexGroupHandler = requireNonNull(indexGroupHandler);
  }

  @Override
  public void apply(@Nonnull final Repository repository) throws Exception {
    repository.attach(configure(viewFacet.get()));
    repository.attach(securityFacet.get());
    repository.attach(contentFacet.get());
    repository.attach(groupFacet.get());
    repository.attach(searchFacet.get());
    repository.attach(browseFacet.get());
  }

  private ViewFacet configure(final ConfigurableViewFacet facet) {
    Router.Builder builder = new Router.Builder();

    builder.route(rootIndexMatcher()
        .handler(timingHandler)
        .handler(assetKindHandler(AssetKind.ROOT_INDEX))
        .handler(securityHandler)
        .handler(exceptionHandler)
        .handler(conditionalRequestHandler)
        .handler(contentHeadersHandler)
        .handler(lastDownloadedHandler)
        .handler(indexGroupHandler)
        .create());

    builder.route(unslashedIndexMatcher()
        .handler(timingHandler)
        .handler(securityHandler)
        .handler(INDEX_REDIRECT)
        .create());

    builder.route(indexMatcher()
        .handler(timingHandler)
        .handler(assetKindHandler(AssetKind.INDEX))
        .handler(securityHandler)
        .handler(exceptionHandler)
        .handler(conditionalRequestHandler)
        .handler(contentHeadersHandler)
        .handler(lastDownloadedHandler)
        .handler(indexGroupHandler)
        .create());

    builder.route(packagesMatcher()
        .handler(timingHandler)
        .handler(assetKindHandler(AssetKind.PACKAGE))
        .handler(securityHandler)
        .handler(exceptionHandler)
        .handler(handlerContributor)
        .handler(conditionalRequestHandler)
        .handler(standardGroupHandler)
        .create());

    addBrowseUnsupportedRoute(builder);

    builder.defaultHandlers(HttpHandlers.notFound());

    facet.configure(builder.create());

    return facet;
  }
}
