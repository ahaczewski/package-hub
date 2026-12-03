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

import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;

import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.group.GroupHandler;
import org.sonatype.nexus.repository.http.HttpResponses;
import org.sonatype.nexus.repository.http.HttpStatus;
import org.sonatype.nexus.repository.npm.internal.NpmPackageId;
import org.sonatype.nexus.repository.npm.internal.NpmPaths;
import org.sonatype.nexus.repository.npm.internal.NpmResponses;
import org.sonatype.nexus.repository.types.HostedType;
import org.sonatype.nexus.repository.types.ProxyType;
import org.sonatype.nexus.repository.view.Content;
import org.sonatype.nexus.repository.view.Context;
import org.sonatype.nexus.repository.view.Response;
import org.sonatype.nexus.repository.view.matchers.token.TokenMatcher;

import org.springframework.stereotype.Component;

/**
 * Serves a group's package root (packument), merged from the package roots of its members.
 *
 * @since 3.next
 */
@Component
public class NpmGroupPackageHandler
    extends GroupHandler
{
  @Override
  protected Response doGet(@Nonnull final Context context, @Nonnull final DispatchedRepositories dispatched)
      throws Exception
  {
    NpmPackageId packageId = NpmPaths.packageId(context.getAttributes().require(TokenMatcher.State.class));
    NpmGroupFacet groupFacet = context.getRepository().facet(NpmGroupFacet.class);

    NpmGroupFacet.MergeStart merge = groupFacet.startMerge();
    Content cached = merge.cache() ? groupFacet.getFromCache(packageId) : null;
    if (cached != null && groupFacet.isFresh(cached)) {
      return HttpResponses.ok(cached);
    }

    Map<Repository, Response> responses = getAll(context, groupFacet.members(), dispatched);
    for (Map.Entry<Repository, Response> entry : responses.entrySet()) {
      // without a hosted member's versions, a public package of the same name would take over
      if (!ProxyType.NAME.equals(entry.getKey().getType().getValue()) && entry.getValue().getStatus().getCode() >= 500) {
        return entry.getValue();
      }
    }
    List<Content> packageRoots = successfulPayloads(responses);
    if (packageRoots.isEmpty()) {
      return cached != null ? HttpResponses.ok(cached) : NpmResponses.packageNotFound(packageId);
    }
    // a proxy that could not answer, say its remote was down, would leave its versions out of the cached merge until
    // the cache expires, while a hosted repository without the package is an answer
    boolean complete = responses.entrySet().stream()
        .allMatch(entry -> entry.getValue().getStatus().isSuccessful()
            || HostedType.NAME.equals(entry.getKey().getType().getValue())
            && entry.getValue().getStatus().getCode() == HttpStatus.NOT_FOUND);
    return HttpResponses.ok(groupFacet.buildPackageRoot(packageId, packageRoots, complete ? merge : merge.uncached()));
  }

  static List<Content> successfulPayloads(final Map<Repository, Response> responses) {
    return responses.values().stream()
        .filter(response -> response.getStatus().isSuccessful() && response.getPayload() instanceof Content)
        .map(response -> (Content) response.getPayload())
        .toList();
  }
}
