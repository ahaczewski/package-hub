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
import java.io.UncheckedIOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import org.sonatype.nexus.repository.content.Asset;
import org.sonatype.nexus.repository.docker.DockerFormat;
import org.sonatype.nexus.repository.view.Content;
import org.sonatype.nexus.repository.view.ContentTypes;
import org.sonatype.nexus.repository.view.Request;
import org.sonatype.nexus.repository.view.Response;
import org.sonatype.nexus.repository.view.Status;
import org.sonatype.nexus.repository.view.payloads.BytesPayload;

import com.fasterxml.jackson.databind.ObjectMapper;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.P_CONTENT_DIGEST;

/**
 * Builds registry responses: JSON bodies, OCI error documents and the headers clients rely on.
 */
public final class DockerResponses
{
  public static final String API_VERSION_HEADER = "Docker-Distribution-API-Version";

  public static final String API_VERSION = "registry/2.0";

  public static final String DIGEST_HEADER = "Docker-Content-Digest";

  public static final String UPLOAD_UUID_HEADER = "Docker-Upload-UUID";

  public static final String LOCATION = "Location";

  public static final String RANGE = "Range";

  static final ObjectMapper MAPPER = new ObjectMapper();

  private DockerResponses() {
  }

  public static Response error(final int status, final String code, final String message) {
    return new Response.Builder()
        .status(Status.failure(status, message))
        .header(API_VERSION_HEADER, API_VERSION)
        .payload(new BytesPayload(errorJson(code, message), ContentTypes.APPLICATION_JSON))
        .build();
  }

  public static byte[] errorJson(final String code, final String message) {
    Map<String, Object> error = new LinkedHashMap<>();
    error.put("code", code);
    error.put("message", message);
    error.put("detail", null);
    return json(Map.of("errors", List.of(error)));
  }

  public static byte[] json(final Object value) {
    try {
      return MAPPER.writeValueAsBytes(value);
    }
    catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public static Response json(final int status, final Object value) {
    return builder(Status.success(status)).payload(new BytesPayload(json(value), ContentTypes.APPLICATION_JSON))
        .build();
  }

  public static Response.Builder builder(final Status status) {
    return new Response.Builder().status(status).header(API_VERSION_HEADER, API_VERSION);
  }

  /**
   * Serves stored content, adding the digest header from the asset's attributes or the given fallback.
   */
  public static Response content(final Content content, @Nullable final String digest) {
    Response.Builder builder = builder(Status.success(200)).payload(content);
    String contentDigest = digest != null ? digest : digestOf(content.getAttributes().get(Asset.class));
    if (contentDigest != null) {
      builder.header(DIGEST_HEADER, contentDigest);
    }
    return builder.build();
  }

  @Nullable
  public static String digestOf(@Nullable final Asset asset) {
    if (asset != null && asset.attributes().get(DockerFormat.NAME) instanceof Map<?, ?> attributes
        && attributes.get(P_CONTENT_DIGEST) instanceof String digest) {
      return digest;
    }
    return null;
  }

  public static String manifestNotFound(final String name, final String reference) {
    return "manifest unknown: " + name + ":" + reference;
  }

  /**
   * The path prefix the client used for this repository: {@code /v2} on a connector port, {@code /v2/<repository>}
   * with path based routing, or the repository URL itself.
   */
  public static String prefix(final Request request, final String repositoryName) {
    Object prefix = request.getAttributes().get(DockerPaths.PREFIX_ATTR);
    return prefix instanceof String value ? value : "/repository/" + repositoryName + "/v2";
  }

  /**
   * The image name as the client knows it; with path based routing it starts with the repository name.
   */
  public static String clientName(final String prefix, final String name) {
    return prefix.startsWith("/v2/") ? prefix.substring(4) + "/" + name : name;
  }

  /**
   * Applies the {@code n} and {@code last} parameters to a sorted list and adds the {@code Link} header of the next
   * page when the list was cut short.
   */
  public static Response page(
      final Request request,
      final String baseUrl,
      final String field,
      final List<String> sorted,
      final Map<String, Object> document)
  {
    String last = request.getParameters().get("last");
    String n = request.getParameters().get("n");
    List<String> items = new ArrayList<>();
    for (String item : sorted) {
      if (last == null || item.compareTo(last) > 0) {
        items.add(item);
      }
    }
    String next = null;
    if (n != null) {
      int limit;
      try {
        limit = Math.max(0, Integer.parseInt(n));
      }
      catch (NumberFormatException e) {
        return error(400, "PAGINATION_NUMBER_INVALID", "invalid number of results requested");
      }
      if (items.size() > limit) {
        items = new ArrayList<>(items.subList(0, limit));
        if (!items.isEmpty()) {
          next = baseUrl + "?n=" + limit + "&last=" + URLEncoder.encode(items.get(items.size() - 1), UTF_8);
        }
      }
    }
    Map<String, Object> body = new LinkedHashMap<>(document);
    body.put(field, items);
    Response.Builder builder = builder(Status.success(200))
        .payload(new BytesPayload(json(body), ContentTypes.APPLICATION_JSON));
    if (next != null) {
      builder.header("Link", "<" + next + ">; rel=\"next\"");
    }
    return builder.build();
  }
}
