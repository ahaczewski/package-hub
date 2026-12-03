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
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import javax.annotation.Nullable;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Reads what the registry needs from image manifests and indexes: their media type and the blobs, child manifests
 * and subject they reference.
 */
public final class DockerManifests
{
  public static final String DOCKER_MANIFEST = "application/vnd.docker.distribution.manifest.v2+json";

  public static final String DOCKER_MANIFEST_LIST = "application/vnd.docker.distribution.manifest.list.v2+json";

  public static final String OCI_MANIFEST = "application/vnd.oci.image.manifest.v1+json";

  public static final String OCI_INDEX = "application/vnd.oci.image.index.v1+json";

  public static final String ACCEPT = String.join(", ", OCI_INDEX, OCI_MANIFEST, DOCKER_MANIFEST_LIST, DOCKER_MANIFEST);

  public static final int MAX_SIZE = 4 * 1024 * 1024;

  private static final Set<String> IMAGES = Set.of(DOCKER_MANIFEST, OCI_MANIFEST);

  private static final Set<String> INDEXES = Set.of(DOCKER_MANIFEST_LIST, OCI_INDEX);

  /**
   * @param blobs config and layer digests, without foreign layers that live outside the registry
   * @param manifests child manifest digests of an index
   */
  public record Manifest(
      String mediaType,
      List<String> blobs,
      List<String> manifests,
      @Nullable String subject,
      @Nullable String artifactType)
  {
  }

  public static class InvalidManifestException
      extends Exception
  {
    public InvalidManifestException(final String message) {
      super(message);
    }
  }

  private DockerManifests() {
  }

  public static Manifest parse(final byte[] bytes, @Nullable final String declaredMediaType)
      throws InvalidManifestException
  {
    JsonNode root;
    try {
      root = DockerResponses.MAPPER.readTree(bytes);
    }
    catch (IOException e) {
      throw new InvalidManifestException("manifest is not valid JSON");
    }
    if (root == null || !root.isObject() || root.path("schemaVersion").asInt() != 2) {
      throw new InvalidManifestException("only schema version 2 manifests are supported");
    }
    String mediaType = mediaType(root, declaredMediaType);
    List<String> blobs = new ArrayList<>();
    List<String> manifests = new ArrayList<>();
    if (IMAGES.contains(mediaType)) {
      addDigest(blobs, root.path("config"));
      for (JsonNode layer : root.path("layers")) {
        if (!layer.has("urls")) {
          addDigest(blobs, layer);
        }
      }
    }
    else {
      for (JsonNode child : root.path("manifests")) {
        addDigest(manifests, child);
      }
    }
    String subject = root.path("subject").path("digest").asText(null);
    if (subject != null && !DockerPaths.isDigest(subject)) {
      throw new InvalidManifestException("unsupported subject digest " + subject);
    }
    String artifactType = root.path("artifactType").asText(null);
    if (artifactType == null && IMAGES.contains(mediaType)) {
      artifactType = root.path("config").path("mediaType").asText(null);
    }
    return new Manifest(mediaType, blobs, manifests, subject, artifactType);
  }

  public static boolean isManifestMediaType(@Nullable final String mediaType) {
    return mediaType != null && (IMAGES.contains(mediaType) || INDEXES.contains(mediaType));
  }

  @Nullable
  public static String baseMediaType(@Nullable final String contentType) {
    if (contentType == null) {
      return null;
    }
    int semicolon = contentType.indexOf(';');
    return (semicolon < 0 ? contentType : contentType.substring(0, semicolon)).trim();
  }

  private static String mediaType(final JsonNode root, @Nullable final String declared) throws InvalidManifestException {
    String body = root.path("mediaType").asText(null);
    String type = baseMediaType(declared);
    if (!isManifestMediaType(type)) {
      type = body;
    }
    if (type == null) {
      type = root.has("manifests") ? OCI_INDEX : OCI_MANIFEST;
    }
    if (!isManifestMediaType(type)) {
      throw new InvalidManifestException("unsupported manifest media type " + type);
    }
    if (body != null && !body.equals(type)) {
      throw new InvalidManifestException("media type " + type + " does not match the manifest's " + body);
    }
    return type;
  }

  private static void addDigest(final List<String> digests, final JsonNode descriptor) throws InvalidManifestException {
    if (descriptor.isMissingNode()) {
      return;
    }
    String digest = descriptor.path("digest").asText("");
    if (!DockerPaths.isDigest(digest)) {
      throw new InvalidManifestException("unsupported digest " + digest);
    }
    digests.add(digest);
  }
}
