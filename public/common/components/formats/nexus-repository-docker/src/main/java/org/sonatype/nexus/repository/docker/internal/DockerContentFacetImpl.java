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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

import javax.annotation.Nullable;

import org.sonatype.nexus.common.hash.HashAlgorithm;
import org.sonatype.nexus.repository.IllegalOperationException;
import org.sonatype.nexus.repository.config.Configuration;
import org.sonatype.nexus.repository.config.WritePolicy;
import org.sonatype.nexus.repository.content.Asset;
import org.sonatype.nexus.repository.content.facet.ContentFacetSupport;
import org.sonatype.nexus.repository.content.fluent.FluentAsset;
import org.sonatype.nexus.repository.content.fluent.FluentComponent;
import org.sonatype.nexus.repository.content.store.FormatStoreManager;
import org.sonatype.nexus.repository.docker.DockerFormat;
import org.sonatype.nexus.repository.docker.internal.DockerManifests.InvalidManifestException;
import org.sonatype.nexus.repository.view.payloads.TempBlob;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import static org.sonatype.nexus.common.entity.Continuations.iterableOf;
import static org.sonatype.nexus.common.entity.Continuations.streamOf;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.BLOB;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.MANIFEST;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.P_CONTENT_DIGEST;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.P_IMAGE_NAME;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.P_IMAGE_TAG;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.P_SUBJECT;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.TAG;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.blobPath;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.manifestPath;
import static org.sonatype.nexus.repository.docker.internal.DockerResponses.digestOf;

@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
@Qualifier(DockerFormat.NAME)
public class DockerContentFacetImpl
    extends ContentFacetSupport
    implements DockerContentFacet
{
  static final List<HashAlgorithm> HASHING = List.of(HashAlgorithm.SHA1, HashAlgorithm.SHA256);

  private static final String OCTET_STREAM = "application/octet-stream";

  private volatile boolean latestRedeployable;

  private final DockerUploads uploads;

  // clients skip uploading what they find here, so a cleanup must not delete it before the push that needs it ends
  private final Cache<String, OffsetDateTime> lastUsed =
      CacheBuilder.newBuilder().expireAfterWrite(Duration.ofDays(1)).build();

  private final ReadWriteLock cleanupLock = new ReentrantReadWriteLock();

  @Autowired
  public DockerContentFacetImpl(
      @Qualifier(DockerFormat.NAME) final FormatStoreManager formatStoreManager,
      final DockerUploads uploads)
  {
    super(formatStoreManager);
    this.uploads = uploads;
  }

  @Override
  protected void doConfigure(final Configuration configuration) throws Exception {
    super.doConfigure(configuration);
    Object latestPolicy = configuration.attributes("storage").get("latestPolicy");
    latestRedeployable = latestPolicy != null && Boolean.parseBoolean(latestPolicy.toString());
  }

  @Override
  protected void doDelete() throws Exception {
    super.doDelete();
    uploads.purge(getRepository().getName(), Duration.ZERO);
  }

  /**
   * Blobs and manifests are addressed by their digest, so storing one again cannot change it; only tags are bound
   * by the write policy, and {@code latest} may be exempt. A read-only repository takes nothing.
   */
  @Override
  protected WritePolicy writePolicy(final Asset asset) {
    WritePolicy policy = super.writePolicy(asset);
    if (policy == WritePolicy.DENY) {
      return policy;
    }
    if (!TAG.equals(asset.kind()) || (latestRedeployable && asset.path().endsWith("/manifests/latest"))) {
      return WritePolicy.ALLOW;
    }
    return policy;
  }

  @Override
  public Optional<FluentAsset> blob(final String digest) {
    return findForUse(blobPath(digest));
  }

  @Override
  public FluentAsset putBlob(final String digest, final TempBlob tempBlob) {
    return blob(digest).orElseGet(() -> assets()
        .path(blobPath(digest))
        .kind(BLOB)
        .blob(tempBlob)
        .attributes(DockerFormat.NAME, Map.of(P_CONTENT_DIGEST, digest))
        .save());
  }

  @Override
  public Optional<FluentAsset> manifest(final String name, final String reference) {
    return findForUse(manifestPath(name, reference));
  }

  private Optional<FluentAsset> findForUse(final String path) {
    cleanupLock.readLock().lock();
    try {
      Optional<FluentAsset> asset = assets().path(path).find();
      asset.ifPresent(found -> lastUsed.put(path, OffsetDateTime.now()));
      return asset;
    }
    finally {
      cleanupLock.readLock().unlock();
    }
  }

  @Override
  public FluentAsset putManifest(
      final String name,
      @Nullable final String tag,
      final String digest,
      final String mediaType,
      final byte[] bytes,
      final Map<String, Object> attributes) throws IOException
  {
    Optional<FluentAsset> existing = tag == null ? Optional.empty() : manifest(name, tag);
    if (existing.isPresent() && digest.equals(digestOf(existing.get()))) {
      return existing.get();
    }
    // refuse before storing anything, so a denied tag push leaves no manifest behind
    if (existing.isPresent() ? !writePolicy(existing.get()).checkUpdateAllowed()
        : tag != null && !getConfiguredWritePolicy().checkCreateAllowed())
    {
      throw new IllegalOperationException("Repository does not allow writing tag " + name + ":" + tag);
    }
    Map<String, Object> manifestAttributes = new LinkedHashMap<>(attributes);
    manifestAttributes.put(P_IMAGE_NAME, name);
    manifestAttributes.put(P_CONTENT_DIGEST, digest);
    FluentAsset byDigest = manifest(name, digest).orElse(null);
    if (byDigest == null) {
      try (TempBlob tempBlob = tempBlob(new ByteArrayInputStream(bytes), mediaType)) {
        byDigest = assets().path(manifestPath(name, digest)).kind(MANIFEST).blob(tempBlob)
            .attributes(DockerFormat.NAME, manifestAttributes).save();
      }
    }
    if (tag == null) {
      return byDigest;
    }
    FluentComponent component = components().name(name).version(tag)
        .attributes(DockerFormat.NAME, Map.of(P_IMAGE_NAME, name, P_IMAGE_TAG, tag)).getOrCreate();
    manifestAttributes.put(P_IMAGE_TAG, tag);
    try (TempBlob tempBlob = tempBlob(new ByteArrayInputStream(bytes), mediaType)) {
      return assets().path(manifestPath(name, tag)).kind(TAG).component(component).blob(tempBlob)
          .attributes(DockerFormat.NAME, manifestAttributes).save();
    }
  }

  @Override
  public boolean deleteManifest(final String name, final String digest) {
    for (String tag : tags(name)) {
      if (manifest(name, tag).filter(asset -> digest.equals(digestOf(asset))).isPresent()) {
        deleteTag(name, tag);
      }
    }
    return manifest(name, digest).map(FluentAsset::delete).orElse(false);
  }

  @Override
  public boolean deleteTag(final String name, final String tag) {
    Optional<FluentComponent> component = components().name(name).version(tag).find();
    if (component.isEmpty()) {
      return false;
    }
    // assets reference their component, so they go first
    component.get().assets().forEach(FluentAsset::delete);
    component.get().delete();
    return true;
  }

  @Override
  public List<String> tags(final String name) {
    return components().versions("", name).stream().sorted().toList();
  }

  @Override
  public List<String> imageNames() {
    return components().names("").stream().sorted().toList();
  }

  @Override
  public List<FluentAsset> manifests(final String name) {
    String prefix = manifestPath(name, "sha256:");
    return streamOf(assets().byFilter("path LIKE #{filterParams.prefix}", Map.of("prefix", prefix + "%"))::browse)
        .filter(asset -> asset.path().startsWith(prefix) && MANIFEST.equals(asset.kind()))
        .toList();
  }

  @Override
  public TempBlob tempBlob(final InputStream in, @Nullable final String contentType) {
    return blobs().ingest(in, contentType != null ? contentType : OCTET_STREAM, HASHING);
  }

  @Override
  public TempBlob tempBlob(final Path file, @Nullable final String contentType) {
    return blobs().ingest(file, contentType != null ? contentType : OCTET_STREAM, HASHING, false);
  }

  @Override
  public int deleteUnreferenced(final Duration grace) throws IOException {
    OffsetDateTime cutoff = OffsetDateTime.now().minus(grace);
    Map<String, FluentAsset> manifests = new HashMap<>();
    Map<String, FluentAsset> blobs = new HashMap<>();
    Deque<String> reachable = new ArrayDeque<>();
    Map<String, List<String>> referrers = new HashMap<>();
    for (FluentAsset asset : iterableOf(assets()::browse)) {
      String digest = digestOf(asset);
      if (digest == null) {
        continue;
      }
      switch (asset.kind()) {
        case TAG -> reachable.add(manifestPath(imageName(asset), digest));
        case MANIFEST -> {
          manifests.put(asset.path(), asset);
          subjectOf(asset).ifPresent(subject ->
              referrers.computeIfAbsent(manifestPath(imageName(asset), subject), key -> new ArrayList<>())
                  .add(asset.path()));
        }
        case BLOB -> blobs.put(digest, asset);
        default -> {
          // not docker content
        }
      }
    }

    // a push by digest may not have tagged its manifests yet
    manifests.values().stream().filter(manifest -> !manifest.created().isBefore(cutoff))
        .forEach(manifest -> reachable.add(manifest.path()));

    Set<String> liveManifests = new HashSet<>();
    Set<String> liveBlobs = new HashSet<>();
    int deleted = 0;
    try {
      mark(reachable, manifests, referrers, liveManifests, liveBlobs);
      for (FluentAsset manifest : manifests.values()) {
        if (liveManifests.contains(manifest.path())) {
          continue;
        }
        if (deleteUnlessUsed(manifest, cutoff)) {
          deleted++;
        }
        else {
          reachable.add(manifest.path());
          mark(reachable, manifests, referrers, liveManifests, liveBlobs);
        }
      }
    }
    catch (InvalidManifestException e) {
      log.warn("Keeping the remaining content of {}, as a manifest in use is unreadable: {}",
          getRepository().getName(), e.getMessage());
      return deleted;
    }
    for (Map.Entry<String, FluentAsset> blob : blobs.entrySet()) {
      FluentAsset asset = blob.getValue();
      if (!liveBlobs.contains(blob.getKey()) && asset.created().isBefore(cutoff) && deleteUnlessUsed(asset, cutoff)) {
        deleted++;
      }
    }
    return deleted;
  }

  private static void mark(
      final Deque<String> reachable,
      final Map<String, FluentAsset> manifests,
      final Map<String, List<String>> referrers,
      final Set<String> liveManifests,
      final Set<String> liveBlobs) throws IOException, InvalidManifestException
  {
    while (!reachable.isEmpty()) {
      String path = reachable.pop();
      FluentAsset manifest = manifests.get(path);
      if (manifest == null || !liveManifests.add(path)) {
        continue;
      }
      reachable.addAll(referrers.getOrDefault(path, List.of()));
      DockerManifests.Manifest parsed;
      try (InputStream in = manifest.download().openInputStream()) {
        parsed = DockerManifests.parse(in.readAllBytes(), manifest.download().getContentType());
      }
      liveBlobs.addAll(parsed.blobs());
      String name = imageName(manifest);
      parsed.manifests().forEach(child -> reachable.add(manifestPath(name, child)));
    }
  }

  private boolean deleteUnlessUsed(final FluentAsset asset, final OffsetDateTime cutoff) {
    cleanupLock.writeLock().lock();
    try {
      OffsetDateTime used = lastUsed.getIfPresent(asset.path());
      if (used != null && !used.isBefore(cutoff)) {
        return false;
      }
      asset.delete();
      return true;
    }
    finally {
      cleanupLock.writeLock().unlock();
    }
  }

  private static String imageName(final Asset asset) {
    String path = asset.path();
    return path.substring("/v2/".length(), path.lastIndexOf("/manifests/"));
  }

  private static Optional<String> subjectOf(final Asset asset) {
    if (asset.attributes().get(DockerFormat.NAME) instanceof Map<?, ?> attributes
        && attributes.get(P_SUBJECT) instanceof String subject) {
      return Optional.of(subject);
    }
    return Optional.empty();
  }
}
