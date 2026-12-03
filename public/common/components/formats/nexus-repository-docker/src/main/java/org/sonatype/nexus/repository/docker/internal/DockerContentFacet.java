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
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.annotation.Nullable;

import org.sonatype.nexus.repository.Facet;
import org.sonatype.nexus.repository.content.facet.ContentFacet;
import org.sonatype.nexus.repository.content.fluent.FluentAsset;
import org.sonatype.nexus.repository.view.payloads.TempBlob;

/**
 * Stores docker content. Blobs are shared by all images of a repository under {@code /v2/-/blobs/<digest>};
 * manifests are stored per image by digest, and each tag is a component whose single asset is a copy of the tagged
 * manifest.
 */
@Facet.Exposed
public interface DockerContentFacet
    extends ContentFacet
{
  Optional<FluentAsset> blob(String digest);

  /**
   * Stores the blob unless it is already present and returns its asset.
   */
  FluentAsset putBlob(String digest, TempBlob tempBlob);

  Optional<FluentAsset> manifest(String name, String reference);

  /**
   * Stores a manifest by digest and, when {@code tag} is given, tags it. Returns the asset of the tag, or of the
   * digest when untagged.
   */
  FluentAsset putManifest(
      String name,
      @Nullable String tag,
      String digest,
      String mediaType,
      byte[] bytes,
      Map<String, Object> attributes) throws IOException;

  /**
   * Deletes a manifest and every tag pointing at it.
   */
  boolean deleteManifest(String name, String digest);

  boolean deleteTag(String name, String tag);

  List<String> tags(String name);

  List<String> imageNames();

  /**
   * Manifests of an image stored by digest.
   */
  List<FluentAsset> manifests(String name);

  TempBlob tempBlob(InputStream in, @Nullable String contentType);

  TempBlob tempBlob(Path file, @Nullable String contentType);

  /**
   * Deletes manifests no tag reaches and blobs no remaining manifest references, sparing content younger than
   * {@code grace} so pushes in progress keep their layers. Returns the number of deleted assets.
   */
  int deleteUnreferenced(Duration grace) throws IOException;
}
