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

import java.util.LinkedHashMap;
import java.util.Map;

import javax.annotation.Nonnull;

import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.group.GroupHandler;
import org.sonatype.nexus.repository.npm.internal.NpmPaths;
import org.sonatype.nexus.repository.npm.internal.NpmResponses;
import org.sonatype.nexus.repository.view.Context;
import org.sonatype.nexus.repository.view.Response;
import org.sonatype.nexus.repository.view.matchers.token.TokenMatcher;

import org.springframework.stereotype.Component;

/**
 * Serves {@code npm dist-tag ls} for a group: every tag of every member, the newest version winning a shared tag.
 *
 * @since 3.next
 */
@Component
public class NpmGroupDistTagsHandler
    extends GroupHandler
{
  @Override
  protected Response doGet(@Nonnull final Context context, @Nonnull final DispatchedRepositories dispatched)
      throws Exception
  {
    NpmGroupFacet groupFacet = context.getRepository().facet(NpmGroupFacet.class);
    Map<Repository, Response> found = new LinkedHashMap<>();
    getAll(context, groupFacet.members(), dispatched).forEach((member, response) -> {
      if (response.getStatus().isSuccessful() && response.getPayload() != null) {
        found.put(member, response);
      }
    });
    if (found.isEmpty()) {
      return NpmResponses.packageNotFound(
          NpmPaths.packageId(context.getAttributes().require(TokenMatcher.State.class)));
    }
    return NpmFacetSupport.mergeDistTagResponse(found);
  }
}
