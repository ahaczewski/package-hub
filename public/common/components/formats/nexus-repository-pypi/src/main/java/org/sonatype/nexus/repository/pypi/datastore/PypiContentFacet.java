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
package org.sonatype.nexus.repository.pypi.datastore;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.annotation.Nullable;

import org.sonatype.nexus.repository.Facet;
import org.sonatype.nexus.repository.content.facet.ContentFacet;
import org.sonatype.nexus.repository.content.fluent.FluentAsset;
import org.sonatype.nexus.repository.content.fluent.FluentComponent;
import org.sonatype.nexus.repository.view.Content;
import org.sonatype.nexus.repository.view.Payload;
import org.sonatype.nexus.repository.view.payloads.TempBlob;
import org.sonatype.nexus.repository.view.payloads.TempBlobPartPayload;

/**
 * @since 3.29
 */
@Facet.Exposed
public interface PypiContentFacet
    extends ContentFacet
{
  Iterable<FluentAsset> browseAssets();

  Optional<FluentAsset> getAsset(final String path);

  boolean delete(final String path);

  FluentAsset saveAsset(
      final String packagePath,
      final FluentComponent component,
      final String assetKind,
      final TempBlob tempBlob);

  FluentAsset saveAsset(
      final String packagePath,
      final String assetKind,
      final TempBlob tempBlob);

  /**
   * Returns the distribution files of a project, by normalized project name, with a bounded number of queries.
   */
  List<FluentAsset> distributions(String normalizedName);

  /**
   * Returns the sorted normalized names of the projects with at least one distribution file, so a project left with
   * only signatures or metadata files is not listed.
   */
  List<String> projectNames();

  FluentComponent findOrCreateComponent(
      final String name,
      final String version,
      final String normalizedName);

  TempBlob getTempBlob(final Payload payload);

  TempBlob getTempBlob(final InputStream content, @Nullable final String contentType);

  /**
   * Saves a distribution file at the given path, attached to the component named in its metadata (or file name).
   */
  FluentAsset savePackage(String path, TempBlob tempBlob) throws IOException;

  /**
   * Saves a file accompanying a distribution (see {@code ContentPypiPathUtils#SIDECAR_SUFFIXES}) at the given path,
   * attached to the component of the distribution.
   */
  FluentAsset saveSidecar(String path, TempBlob tempBlob);

  /**
   * @since 3.next
   */
  FluentAsset putWheel(String filename, Map<String, String> attributes, TempBlob tempBlob, String name);

  /**
   * @since 3.next
   */
  Content getPackage(String packagePath);

  /**
   * @since 3.next
   */
  Content putWheelSignature(String name, String version, TempBlobPartPayload gpgPayload);
}
