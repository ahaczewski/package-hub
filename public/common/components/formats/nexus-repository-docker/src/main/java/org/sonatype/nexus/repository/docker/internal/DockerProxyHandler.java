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

import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;

import org.sonatype.nexus.repository.docker.internal.DockerPaths.DockerPath;
import org.sonatype.nexus.repository.proxy.ProxyFacet;
import org.sonatype.nexus.repository.view.Content;
import org.sonatype.nexus.repository.view.Context;
import org.sonatype.nexus.repository.view.Handler;
import org.sonatype.nexus.repository.view.Request;
import org.sonatype.nexus.repository.view.Response;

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
 * Serves the registry API of proxy repositories: manifests and blobs come through the proxy cache, tags from the
 * remote registry when it answers, everything else from what was cached. Proxies are read-only.
 */
@Component
public class DockerProxyHandler
    implements Handler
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
      return error(405, "UNSUPPORTED", "proxy repositories are read-only");
    }
    DockerContentFacet content = context.getRepository().facet(DockerContentFacet.class);
    String prefix = prefix(request, context.getRepository().getName());
    return switch (path.kind()) {
      case PING -> json(200, Map.of());
      case CATALOG -> DockerHostedHandler.catalog(request, content, prefix);
      case REFERRERS -> DockerHostedHandler.referrers(request, content, path.name(), path.reference());
      case TAGS -> tags(context, request, content, prefix, path.name());
      case MANIFEST, BLOB -> {
        Content found = context.getRepository().facet(ProxyFacet.class).get(context);
        if (found != null) {
          yield DockerResponses.content(found, path.isDigest() ? path.reference() : null);
        }
        yield path.kind() == DockerPaths.Kind.BLOB
            ? error(404, "BLOB_UNKNOWN", "blob unknown to registry")
            : error(404, "MANIFEST_UNKNOWN", manifestNotFound(path.name(), path.reference()));
      }
      default -> DockerHostedHandler.unsupported();
    };
  }

  private static Response tags(
      final Context context,
      final Request request,
      final DockerContentFacet content,
      final String prefix,
      final String name)
  {
    List<String> remote = context.getRepository().facet(DockerProxyFacet.class).remoteTags(name);
    if (remote == null) {
      return DockerHostedHandler.tags(request, content, prefix, name);
    }
    return page(request, prefix + "/" + name + "/tags/list", "tags", remote.stream().sorted().toList(),
        Map.of("name", clientName(prefix, name)));
  }
}
