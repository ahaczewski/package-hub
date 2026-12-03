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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.sonatype.nexus.common.hash.HashAlgorithm;
import org.sonatype.nexus.repository.IllegalOperationException;
import org.sonatype.nexus.repository.content.AssetBlob;
import org.sonatype.nexus.repository.content.fluent.FluentAsset;
import org.sonatype.nexus.repository.docker.DockerFormat;
import org.sonatype.nexus.repository.docker.internal.DockerManifests.InvalidManifestException;
import org.sonatype.nexus.repository.docker.internal.DockerManifests.Manifest;
import org.sonatype.nexus.repository.docker.internal.DockerPaths.DockerPath;
import org.sonatype.nexus.repository.security.SecurityFacet;
import org.sonatype.nexus.repository.view.Context;
import org.sonatype.nexus.repository.view.Handler;
import org.sonatype.nexus.repository.view.Payload;
import org.sonatype.nexus.repository.view.Request;
import org.sonatype.nexus.repository.view.Response;
import org.sonatype.nexus.repository.view.Status;
import org.sonatype.nexus.repository.view.payloads.BytesPayload;
import org.sonatype.nexus.repository.view.payloads.TempBlob;

import com.google.common.hash.Hashing;
import org.apache.shiro.authz.AuthorizationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.P_ARTIFACT_TYPE;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.P_MEDIA_TYPE;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.P_SUBJECT;
import static org.sonatype.nexus.repository.docker.internal.DockerResponses.DIGEST_HEADER;
import static org.sonatype.nexus.repository.docker.internal.DockerResponses.LOCATION;
import static org.sonatype.nexus.repository.docker.internal.DockerResponses.RANGE;
import static org.sonatype.nexus.repository.docker.internal.DockerResponses.UPLOAD_UUID_HEADER;
import static org.sonatype.nexus.repository.docker.internal.DockerResponses.builder;
import static org.sonatype.nexus.repository.docker.internal.DockerResponses.clientName;
import static org.sonatype.nexus.repository.docker.internal.DockerResponses.digestOf;
import static org.sonatype.nexus.repository.docker.internal.DockerResponses.error;
import static org.sonatype.nexus.repository.docker.internal.DockerResponses.json;
import static org.sonatype.nexus.repository.docker.internal.DockerResponses.manifestNotFound;
import static org.sonatype.nexus.repository.docker.internal.DockerResponses.page;
import static org.sonatype.nexus.repository.docker.internal.DockerResponses.prefix;
import static org.sonatype.nexus.repository.http.HttpMethods.DELETE;
import static org.sonatype.nexus.repository.http.HttpMethods.GET;
import static org.sonatype.nexus.repository.http.HttpMethods.HEAD;
import static org.sonatype.nexus.repository.http.HttpMethods.PATCH;
import static org.sonatype.nexus.repository.http.HttpMethods.POST;
import static org.sonatype.nexus.repository.http.HttpMethods.PUT;

/**
 * Serves the registry API of hosted repositories: pulls, chunked and monolithic blob uploads, manifest pushes and
 * deletes, tag listing, catalog and referrers. The read operations are shared with proxy repositories.
 */
@Component
public class DockerHostedHandler
    implements Handler
{
  private static final Pattern CONTENT_RANGE = Pattern.compile("(?:bytes )?(\\d{1,18})-(\\d{1,18})");

  private final DockerUploads uploads;

  private final Set<String> activeUploads = ConcurrentHashMap.newKeySet();

  @Autowired
  public DockerHostedHandler(final DockerUploads uploads) {
    this.uploads = requireNonNull(uploads);
  }

  @Nonnull
  @Override
  public Response handle(@Nonnull final Context context) throws Exception {
    Request request = context.getRequest();
    DockerPath path = DockerPaths.parse(request.getPath());
    if (path == null) {
      return error(404, "NAME_UNKNOWN", "repository name not known to registry");
    }
    DockerContentFacet content = context.getRepository().facet(DockerContentFacet.class);
    String repository = context.getRepository().getName();
    String prefix = prefix(request, repository);
    String method = request.getAction();
    boolean read = GET.equals(method) || HEAD.equals(method);
    return switch (path.kind()) {
      case PING -> json(200, Map.of());
      case CATALOG -> read ? catalog(request, content, prefix) : unsupported();
      case TAGS -> read ? tags(request, content, prefix, path.name()) : unsupported();
      case REFERRERS -> read ? referrers(request, content, path.name(), path.reference()) : unsupported();
      case MANIFEST -> switch (method) {
        case GET, HEAD -> manifest(content, path.name(), path.reference());
        case PUT -> putManifest(context, content, prefix, path);
        case DELETE -> deleteManifest(content, path);
        default -> unsupported();
      };
      case BLOB -> read ? blob(content, path.reference()) : unsupported();
      case UPLOAD_START -> POST.equals(method) ? startUpload(context, content, prefix, path.name()) : unsupported();
      case UPLOAD -> upload(request, content, repository, prefix, path);
    };
  }

  static Response unsupported() {
    return error(405, "UNSUPPORTED", "the operation is unsupported");
  }

  static Response catalog(final Request request, final DockerContentFacet content, final String prefix) {
    return page(request, prefix + "/_catalog", "repositories", content.imageNames(), Map.of());
  }

  static Response tags(final Request request, final DockerContentFacet content, final String prefix, final String name) {
    List<String> tags = content.tags(name);
    if (tags.isEmpty() && content.manifests(name).isEmpty()) {
      return error(404, "NAME_UNKNOWN", "repository name not known to registry");
    }
    return page(request, prefix + "/" + name + "/tags/list", "tags", tags, Map.of("name", clientName(prefix, name)));
  }

  static Response manifest(final DockerContentFacet content, final String name, final String reference) {
    return content.manifest(name, reference)
        .map(asset -> DockerResponses.content(asset.download(), digestOf(asset)))
        .orElseGet(() -> error(404, "MANIFEST_UNKNOWN", manifestNotFound(name, reference)));
  }

  static Response blob(final DockerContentFacet content, final String digest) {
    return content.blob(digest)
        .map(asset -> DockerResponses.content(asset.download(), digest))
        .orElseGet(() -> error(404, "BLOB_UNKNOWN", "blob unknown to registry"));
  }

  static Response referrers(
      final Request request,
      final DockerContentFacet content,
      final String name,
      final String digest)
  {
    String artifactType = request.getParameters().get("artifactType");
    List<Map<String, Object>> descriptors = new ArrayList<>();
    for (FluentAsset manifest : content.manifests(name)) {
      if (!(manifest.attributes().get(DockerFormat.NAME) instanceof Map<?, ?> attributes)
          || !digest.equals(attributes.get(P_SUBJECT))) {
        continue;
      }
      Object type = attributes.get(P_ARTIFACT_TYPE);
      if (artifactType != null && !artifactType.equals(type)) {
        continue;
      }
      Map<String, Object> descriptor = new LinkedHashMap<>();
      descriptor.put("mediaType", attributes.get(P_MEDIA_TYPE));
      descriptor.put("digest", digestOf(manifest));
      descriptor.put("size", manifest.blob().map(AssetBlob::blobSize).orElse(0L));
      if (type != null) {
        descriptor.put("artifactType", type);
      }
      descriptors.add(descriptor);
    }
    Map<String, Object> index = new LinkedHashMap<>();
    index.put("schemaVersion", 2);
    index.put("mediaType", DockerManifests.OCI_INDEX);
    index.put("manifests", descriptors);
    Response.Builder builder = builder(Status.success(200))
        .payload(new BytesPayload(DockerResponses.json(index), DockerManifests.OCI_INDEX));
    if (artifactType != null) {
      builder.header("OCI-Filters-Applied", "artifactType");
    }
    return builder.build();
  }

  private Response putManifest(
      final Context context,
      final DockerContentFacet content,
      final String prefix,
      final DockerPath path) throws IOException
  {
    Request request = context.getRequest();
    byte[] bytes;
    try (InputStream in = request.getPayload().openInputStream()) {
      bytes = in.readNBytes(DockerManifests.MAX_SIZE + 1);
    }
    if (bytes.length > DockerManifests.MAX_SIZE) {
      return error(413, "SIZE_INVALID", "manifest exceeds " + DockerManifests.MAX_SIZE + " bytes");
    }
    String digest = sha256(bytes);
    if (path.isDigest() && !path.reference().equals(digest)) {
      return error(400, "DIGEST_INVALID", "provided digest did not match uploaded content");
    }
    Manifest manifest;
    try {
      manifest = DockerManifests.parse(bytes, request.getHeaders().get("Content-Type"));
    }
    catch (InvalidManifestException e) {
      return error(400, "MANIFEST_INVALID", e.getMessage());
    }
    for (String blob : manifest.blobs()) {
      if (content.blob(blob).isEmpty()) {
        return error(400, "MANIFEST_BLOB_UNKNOWN", "blob unknown to registry: " + blob);
      }
    }
    for (String child : manifest.manifests()) {
      if (content.manifest(path.name(), child).isEmpty()) {
        return error(400, "MANIFEST_BLOB_UNKNOWN", "manifest unknown to registry: " + child);
      }
    }
    if (!path.isDigest()) {
      Optional<FluentAsset> tagged = content.manifest(path.name(), path.reference());
      if (tagged.isPresent() && !digest.equals(digestOf(tagged.get()))) {
        DockerSecurityFacet.ensureOverwritePermitted(context.getRepository().facet(SecurityFacet.class), request);
      }
    }
    Map<String, Object> attributes = new LinkedHashMap<>();
    attributes.put(P_MEDIA_TYPE, manifest.mediaType());
    if (manifest.subject() != null) {
      attributes.put(P_SUBJECT, manifest.subject());
    }
    if (manifest.artifactType() != null) {
      attributes.put(P_ARTIFACT_TYPE, manifest.artifactType());
    }
    try {
      content.putManifest(path.name(), path.isDigest() ? null : path.reference(), digest, manifest.mediaType(), bytes,
          attributes);
    }
    catch (IllegalOperationException e) {
      return error(403, "DENIED", "tag " + path.reference() + " already exists and the repository does not allow"
          + " redeploying it");
    }
    Response.Builder builder = builder(Status.success(201))
        .header(LOCATION, prefix + "/" + path.name() + "/manifests/" + digest)
        .header(DIGEST_HEADER, digest);
    if (manifest.subject() != null) {
      builder.header("OCI-Subject", manifest.subject());
    }
    return builder.build();
  }

  private static Response deleteManifest(final DockerContentFacet content, final DockerPath path) {
    boolean deleted = path.isDigest()
        ? content.deleteManifest(path.name(), path.reference())
        : content.deleteTag(path.name(), path.reference());
    return deleted ? builder(Status.success(202)).build()
        : error(404, "MANIFEST_UNKNOWN", manifestNotFound(path.name(), path.reference()));
  }

  private Response startUpload(
      final Context context,
      final DockerContentFacet content,
      final String prefix,
      final String name) throws IOException
  {
    Request request = context.getRequest();
    String mount = request.getParameters().get("mount");
    if (mount != null && DockerPaths.isDigest(mount) && content.blob(mount).isPresent()
        && mayRead(context, localName(prefix, request.getParameters().get("from")), mount))
    {
      return blobCreated(prefix, name, mount);
    }
    String digest = request.getParameters().get("digest");
    if (digest != null) {
      try (InputStream in = request.getPayload().openInputStream();
           TempBlob tempBlob = content.tempBlob(in, null)) {
        return complete(content, tempBlob, digest, prefix, name);
      }
    }
    String uuid = uploads.start(context.getRepository().getName(), name);
    return uploadAccepted(prefix, name, uuid, 0, 202);
  }

  /**
   * The image name within this repository of a name as clients see it, or {@code null} if it is not in this
   * repository.
   */
  @Nullable
  private static String localName(final String prefix, @Nullable final String clientName) {
    if (clientName == null || !prefix.startsWith("/v2/")) {
      return clientName;
    }
    String repository = prefix.substring(4) + "/";
    return clientName.startsWith(repository) ? clientName.substring(repository.length()) : null;
  }

  /**
   * A mount copies a blob the client names by the image it comes from, so the client must be allowed to pull it
   * from there; a mount that is not allowed falls back to a regular upload, as the spec prescribes.
   */
  private static boolean mayRead(final Context context, @Nullable final String from, final String digest) {
    if (from == null) {
      return false;
    }
    DockerPath source = DockerPaths.parse("/v2/" + from + "/blobs/" + digest);
    if (source == null || source.kind() != DockerPaths.Kind.BLOB) {
      return false;
    }
    try {
      context.getRepository().facet(SecurityFacet.class)
          .ensurePermitted(new Request.Builder().action(GET).path("/v2/" + from + "/blobs/" + digest).build());
      return true;
    }
    catch (AuthorizationException e) {
      return false;
    }
  }

  private Response upload(
      final Request request,
      final DockerContentFacet content,
      final String repository,
      final String prefix,
      final DockerPath path) throws IOException
  {
    // a completing upload is hashed and then linked into the blob store, so no other request may write to it
    if (!activeUploads.add(path.reference())) {
      return error(429, "TOOMANYREQUESTS", "another request is writing to this upload");
    }
    try {
      return lockedUpload(request, content, repository, prefix, path);
    }
    finally {
      activeUploads.remove(path.reference());
    }
  }

  private Response lockedUpload(
      final Request request,
      final DockerContentFacet content,
      final String repository,
      final String prefix,
      final DockerPath path) throws IOException
  {
    String uuid = path.reference();
    Optional<Path> found = uploads.find(repository, path.name(), uuid);
    if (found.isEmpty()) {
      return error(404, "BLOB_UPLOAD_UNKNOWN", "blob upload unknown to registry");
    }
    Path file = found.get();
    switch (request.getAction()) {
      case GET:
        return uploadAccepted(prefix, path.name(), uuid, Files.size(file), 204);
      case DELETE:
        uploads.delete(repository, path.name(), uuid);
        return builder(Status.success(204)).build();
      case PATCH: {
        long before = Files.size(file);
        String contentRange = request.getHeaders().get("Content-Range");
        Matcher range = contentRange == null ? null : CONTENT_RANGE.matcher(contentRange.trim());
        if (range != null && (!range.matches() || Long.parseLong(range.group(1)) != before)) {
          return rangeInvalid(prefix, path.name(), uuid, before);
        }
        long size = append(request, file);
        if (range != null && Long.parseLong(range.group(2)) != size - 1) {
          uploads.truncate(file, before);
          return rangeInvalid(prefix, path.name(), uuid, before);
        }
        return uploadAccepted(prefix, path.name(), uuid, size, 202);
      }
      case PUT: {
        String digest = request.getParameters().get("digest");
        if (digest == null) {
          return error(400, "DIGEST_INVALID", "the digest parameter is required to complete an upload");
        }
        append(request, file);
        Response response;
        try (TempBlob tempBlob = content.tempBlob(file, null)) {
          response = complete(content, tempBlob, digest, prefix, path.name());
        }
        uploads.delete(repository, path.name(), uuid);
        return response;
      }
      default:
        return unsupported();
    }
  }

  private long append(final Request request, final Path file) throws IOException {
    Payload payload = request.getPayload();
    if (payload == null) {
      return Files.size(file);
    }
    try (InputStream in = payload.openInputStream()) {
      return uploads.append(file, in);
    }
  }

  private static Response complete(
      final DockerContentFacet content,
      final TempBlob tempBlob,
      final String digest,
      final String prefix,
      final String name)
  {
    if (!DockerPaths.isDigest(digest)) {
      return error(400, "DIGEST_INVALID", "unsupported digest " + digest);
    }
    String actual = "sha256:" + tempBlob.getHashes().get(HashAlgorithm.SHA256);
    if (!actual.equals(digest)) {
      return error(400, "DIGEST_INVALID", "provided digest did not match uploaded content");
    }
    try {
      content.putBlob(digest, tempBlob);
    }
    catch (IllegalOperationException e) {
      return error(403, "DENIED", "the repository does not allow deploying");
    }
    return blobCreated(prefix, name, digest);
  }

  private static Response rangeInvalid(final String prefix, final String name, final String uuid, final long size) {
    return new Response.Builder()
        .copy(error(416, "BLOB_UPLOAD_INVALID", "content range does not continue the upload"))
        .header(LOCATION, prefix + "/" + name + "/blobs/uploads/" + uuid)
        .header(RANGE, range(size))
        .build();
  }

  private static Response blobCreated(final String prefix, final String name, final String digest) {
    return builder(Status.success(201))
        .header(LOCATION, prefix + "/" + name + "/blobs/" + digest)
        .header(DIGEST_HEADER, digest)
        .build();
  }

  private static Response uploadAccepted(
      final String prefix,
      final String name,
      final String uuid,
      final long size,
      final int status)
  {
    return builder(Status.success(status))
        .header(LOCATION, prefix + "/" + name + "/blobs/uploads/" + uuid)
        .header(RANGE, range(size))
        .header(UPLOAD_UUID_HEADER, uuid)
        .build();
  }

  private static String range(final long size) {
    return "0-" + Math.max(0, size - 1);
  }

  static String sha256(final byte[] bytes) {
    return "sha256:" + Hashing.sha256().hashBytes(bytes);
  }

  @Nullable
  static String headerOrNull(final Request request, final String name) {
    return request.getHeaders().get(name);
  }
}
