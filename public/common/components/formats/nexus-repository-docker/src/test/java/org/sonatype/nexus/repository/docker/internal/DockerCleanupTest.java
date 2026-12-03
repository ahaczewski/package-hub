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
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.sonatype.nexus.common.collect.NestedAttributesMap;
import org.sonatype.nexus.common.entity.Continuation;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.content.fluent.FluentAsset;
import org.sonatype.nexus.repository.content.fluent.FluentAssetBuilder;
import org.sonatype.nexus.repository.content.fluent.FluentAssets;
import org.sonatype.nexus.repository.content.store.FormatStoreManager;
import org.sonatype.nexus.repository.docker.DockerFormat;
import org.sonatype.nexus.repository.view.Content;

import org.junit.Before;
import org.junit.Test;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.BLOB;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.MANIFEST;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.P_CONTENT_DIGEST;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.TAG;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.blobPath;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.manifestPath;

public class DockerCleanupTest
{
  private static final Duration GRACE = Duration.ofHours(24);

  private static final OffsetDateTime OLD = OffsetDateTime.now().minusDays(7);

  private static final OffsetDateTime RECENT = OffsetDateTime.now();

  private static final String LAYER = digest('a');

  private static final String CONFIG = digest('b');

  private static final String IMAGE = digest('c');

  private final List<FluentAsset> stored = new ArrayList<>();

  private final List<String> deleted = new ArrayList<>();

  private final DockerContentFacetImpl underTest =
      spy(new DockerContentFacetImpl(mock(FormatStoreManager.class), mock(DockerUploads.class)));

  /** Runs once the cleanup has listed the repository, like a push that overlaps with it. */
  private Runnable duringCleanup = () -> {
  };

  @Before
  public void setUp() throws Exception {
    FluentAssets assets = mock(FluentAssets.class);
    doReturn(assets).when(underTest).assets();
    underTest.attach(mock(Repository.class));
    when(assets.browse(anyInt(), any())).thenAnswer(call -> {
      Page page = new Page();
      if (call.getArgument(1) == null) {
        page.addAll(stored);
        duringCleanup.run();
      }
      return page;
    });
    when(assets.path(anyString())).thenAnswer(call -> {
      FluentAssetBuilder builder = mock(FluentAssetBuilder.class);
      Optional<FluentAsset> found = stored.stream()
          .filter(asset -> asset.path().equals(call.getArgument(0)) && !deleted.contains(asset.path())).findFirst();
      when(builder.find()).thenReturn(found);
      return builder;
    });
  }

  @Test
  public void unusedContentIsDeleted() throws Exception {
    image(OLD);
    underTest.deleteUnreferenced(GRACE);
    assertThat(deleted, containsInAnyOrder(manifestPath("app", IMAGE), blobPath(LAYER), blobPath(CONFIG)));
  }

  @Test
  public void taggedContentIsKept() throws Exception {
    image(OLD);
    store(manifestPath("app", "1.0"), TAG, IMAGE, OLD, "");
    underTest.deleteUnreferenced(GRACE);
    assertThat(deleted, empty());
  }

  @Test
  public void oldLayersOfARecentUntaggedManifestAreKept() throws Exception {
    image(RECENT);
    underTest.deleteUnreferenced(GRACE);
    assertThat(deleted, empty());
  }

  @Test
  public void contentAnOverlappingPushRefersToIsKept() throws Exception {
    image(OLD);
    duringCleanup = () -> {
      underTest.blob(LAYER);
      underTest.blob(CONFIG);
    };
    underTest.deleteUnreferenced(Duration.ZERO);
    assertThat(deleted, containsInAnyOrder(manifestPath("app", IMAGE)));
  }

  @Test
  public void layersOfAManifestAnOverlappingPushRefersToAreKept() throws Exception {
    image(OLD);
    duringCleanup = () -> underTest.manifest("app", IMAGE);
    underTest.deleteUnreferenced(GRACE);
    assertThat(deleted, empty());
  }

  @Test
  public void nothingIsDeletedWhenAManifestInUseIsUnreadable() throws Exception {
    image(OLD);
    store(manifestPath("app", digest('d')), MANIFEST, digest('d'), OLD, "not json");
    store(manifestPath("app", "1.0"), TAG, digest('d'), OLD, "");
    underTest.deleteUnreferenced(GRACE);
    assertThat(deleted, empty());
  }

  private void image(final OffsetDateTime manifestCreated) throws Exception {
    store(blobPath(LAYER), BLOB, LAYER, OLD, "");
    store(blobPath(CONFIG), BLOB, CONFIG, OLD, "");
    store(manifestPath("app", IMAGE), MANIFEST, IMAGE, manifestCreated, """
        {"schemaVersion": 2, "mediaType": "%s",
         "config": {"mediaType": "application/vnd.oci.image.config.v1+json", "size": 1, "digest": "%s"},
         "layers": [{"mediaType": "application/vnd.oci.image.layer.v1.tar", "size": 1, "digest": "%s"}]}
        """.formatted("application/vnd.oci.image.manifest.v1+json", CONFIG, LAYER));
  }

  private void store(
      final String path,
      final String kind,
      final String digest,
      final OffsetDateTime created,
      final String body) throws Exception
  {
    FluentAsset asset = mock(FluentAsset.class);
    when(asset.path()).thenReturn(path);
    when(asset.kind()).thenReturn(kind);
    when(asset.created()).thenReturn(created);
    when(asset.attributes()).thenReturn(new NestedAttributesMap("attributes",
        new HashMap<>(Map.of(DockerFormat.NAME, new HashMap<>(Map.of(P_CONTENT_DIGEST, digest))))));
    Content content = mock(Content.class);
    when(content.openInputStream()).thenAnswer(call -> new ByteArrayInputStream(body.getBytes(UTF_8)));
    when(content.getContentType()).thenReturn("application/vnd.oci.image.manifest.v1+json");
    when(asset.download()).thenReturn(content);
    when(asset.delete()).thenAnswer(call -> deleted.add(path));
    stored.add(asset);
  }

  private static class Page
      extends ArrayList<FluentAsset>
      implements Continuation<FluentAsset>
  {
    @Override
    public String nextContinuationToken() {
      return "end";
    }
  }

  private static String digest(final char fill) {
    return "sha256:" + String.valueOf(fill).repeat(64);
  }
}
