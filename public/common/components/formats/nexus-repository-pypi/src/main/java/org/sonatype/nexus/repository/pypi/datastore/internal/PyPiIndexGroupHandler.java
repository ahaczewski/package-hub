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

import org.springframework.stereotype.Component;

import java.util.Map;

import javax.annotation.Nonnull;
import org.springframework.beans.factory.annotation.Autowired;

import org.sonatype.nexus.common.template.TemplateHelper;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.group.GroupHandler;
import org.sonatype.nexus.repository.http.HttpResponses;
import org.sonatype.nexus.repository.pypi.AssetKind;
import org.sonatype.nexus.repository.view.Content;
import org.sonatype.nexus.repository.view.Context;
import org.sonatype.nexus.repository.view.Response;
import org.sonatype.nexus.repository.view.matchers.token.TokenMatcher;

import static com.google.common.base.Preconditions.checkNotNull;
import static org.sonatype.nexus.repository.pypi.datastore.internal.ContentPypiPathUtils.indexPath;
import static org.sonatype.nexus.repository.pypi.AssetKind.ROOT_INDEX;
import static org.sonatype.nexus.repository.pypi.internal.PyPiGroupUtils.lazyMergeResult;
import static org.sonatype.nexus.repository.pypi.PyPiPathUtils.name;
import static org.sonatype.nexus.repository.pypi.PyPiPathUtils.normalizeName;

/**
 * Support for merging PyPI simple indexes together.
 *
 * @since 3.29
 */
@Component
public class PyPiIndexGroupHandler
    extends GroupHandler
{
  private final TemplateHelper templateHelper;

  @Autowired
  public PyPiIndexGroupHandler(final TemplateHelper templateHelper) {
    this.templateHelper = checkNotNull(templateHelper);
  }

  @Override
  protected Response doGet(@Nonnull final Context context,
                           @Nonnull final DispatchedRepositories dispatched)
      throws Exception
  {
    checkNotNull(context);
    checkNotNull(dispatched);

    AssetKind assetKind = context.getAttributes().get(AssetKind.class);
    String name = ROOT_INDEX == assetKind
        ? ""
        : normalizeName(name(context.getAttributes().require(TokenMatcher.State.class)));
    String path = ROOT_INDEX == assetKind ? indexPath() : indexPath(name);

    PyPiGroupFacet groupFacet = context.getRepository().facet(PyPiGroupFacet.class);
    PyPiGroupFacet.MergeStart merge = groupFacet.startMerge();
    Content content = merge.cache() ? groupFacet.getFromCache(path, assetKind) : null;
    if (content != null && groupFacet.isFresh(content)) {
      return HttpResponses.ok(content);
    }

    Map<Repository, Response> memberResponses = getAll(context, groupFacet.members(), dispatched);

    if (memberResponses.values().stream().noneMatch(response -> response.getStatus().isSuccessful())) {
      return content != null ? HttpResponses.ok(content) : HttpResponses.notFound();
    }

    return HttpResponses.ok(
        groupFacet.buildIndexRoot(path, lazyMergeResult(name, assetKind, memberResponses, templateHelper), merge));
  }
}
