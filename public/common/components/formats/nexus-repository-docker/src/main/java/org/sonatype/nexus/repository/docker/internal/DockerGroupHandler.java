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

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.TreeSet;

import javax.annotation.Nonnull;

import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.docker.internal.DockerPaths.DockerPath;
import org.sonatype.nexus.repository.group.GroupFacet;
import org.sonatype.nexus.repository.group.GroupHandler;
import org.sonatype.nexus.repository.view.Context;
import org.sonatype.nexus.repository.view.Parameters;
import org.sonatype.nexus.repository.view.Request;
import org.sonatype.nexus.repository.view.Response;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import static org.sonatype.nexus.repository.docker.internal.DockerResponses.clientName;
import static org.sonatype.nexus.repository.docker.internal.DockerResponses.error;
import static org.sonatype.nexus.repository.docker.internal.DockerResponses.json;
import static org.sonatype.nexus.repository.docker.internal.DockerResponses.manifestNotFound;
import static org.sonatype.nexus.repository.docker.internal.DockerResponses.page;
import static org.sonatype.nexus.repository.docker.internal.DockerResponses.prefix;
import static org.sonatype.nexus.repository.http.HttpMethods.GET;
import static org.sonatype.nexus.repository.http.HttpMethods.HEAD;

/**
 * Serves the registry API of group repositories: manifests and blobs from the first member that has them, tags and
 * catalog merged across members. Pushing goes to a hosted member directly.
 */
@Component
public class DockerGroupHandler
    extends GroupHandler
{
  @Nonnull
  @Override
  public Response handle(@Nonnull final Context context) throws Exception {
    Request request = context.getRequest();
    DockerPath path = DockerPaths.parse(request.getPath());
    if (path == null) {
      return error(404, "NAME_UNKNOWN", "repository name not known to registry");
    }
    if (!GET.equals(request.getAction()) && !HEAD.equals(request.getAction())) {
      return error(405, "UNSUPPORTED", "pushing to a group repository is not supported, push to a hosted member");
    }
    String prefix = prefix(request, context.getRepository().getName());
    return switch (path.kind()) {
      case PING -> json(200, Map.of());
      case CATALOG -> merged(context, path, "repositories", prefix + "/_catalog", Map.of());
      case TAGS -> merged(context, path, "tags", prefix + "/" + path.name() + "/tags/list",
          Map.of("name", clientName(prefix, path.name())));
      default -> super.handle(context);
    };
  }

  @Override
  protected Response notFoundResponse(final Context context) {
    DockerPath path = DockerPaths.parse(context.getRequest().getPath());
    if (path != null && path.kind() == DockerPaths.Kind.BLOB) {
      return error(404, "BLOB_UNKNOWN", "blob unknown to registry");
    }
    if (path != null && path.kind() == DockerPaths.Kind.MANIFEST) {
      return error(404, "MANIFEST_UNKNOWN", manifestNotFound(path.name(), path.reference()));
    }
    return error(404, "NAME_UNKNOWN", "repository name not known to registry");
  }

  private Response merged(
      final Context context,
      final DockerPath path,
      final String field,
      final String baseUrl,
      final Map<String, Object> document) throws Exception
  {
    Request request = context.getRequest();
    // members must answer with everything; the group pages the merged list itself
    Request unpaged = new Request.Builder().copy(request).parameters(new Parameters()).build();
    DispatchedRepositories dispatched = request.getAttributes().getOrCreate(DispatchedRepositories.class);
    TreeSet<String> merged = new TreeSet<>();
    boolean found = false;
    for (Map.Entry<Repository, Response> entry : getAll(unpaged, context,
        context.getRepository().facet(GroupFacet.class).members(), dispatched).entrySet())
    {
      Response response = entry.getValue();
      if (!response.getStatus().isSuccessful() || response.getPayload() == null) {
        continue;
      }
      found = true;
      read(response).path(field).forEach(item -> merged.add(item.asText()));
    }
    if (!found && path.kind() == DockerPaths.Kind.TAGS) {
      return error(404, "NAME_UNKNOWN", "repository name not known to registry");
    }
    return page(request, baseUrl, field, merged.stream().toList(), document);
  }

  private static JsonNode read(final Response response) throws IOException {
    try (InputStream in = response.getPayload().openInputStream()) {
      return DockerResponses.MAPPER.readTree(in);
    }
  }
}
