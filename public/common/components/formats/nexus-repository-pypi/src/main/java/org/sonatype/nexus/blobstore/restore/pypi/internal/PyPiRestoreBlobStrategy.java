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
package org.sonatype.nexus.blobstore.restore.pypi.internal;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

import javax.annotation.Nonnull;

import org.sonatype.nexus.blobstore.api.Blob;
import org.sonatype.nexus.blobstore.api.BlobStore;
import org.sonatype.nexus.blobstore.restore.datastore.BaseRestoreBlobStrategy;
import org.sonatype.nexus.blobstore.restore.datastore.DataStoreRestoreBlobData;
import org.sonatype.nexus.common.log.DryRunPrefix;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.manager.RepositoryManager;
import org.sonatype.nexus.repository.pypi.AssetKind;
import org.sonatype.nexus.repository.pypi.PyPiFormat;
import org.sonatype.nexus.repository.pypi.datastore.PypiContentFacet;
import org.sonatype.nexus.repository.view.payloads.TempBlob;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;
import static org.sonatype.nexus.repository.pypi.datastore.internal.ContentPypiPathUtils.isIndex;
import static org.sonatype.nexus.repository.pypi.datastore.internal.ContentPypiPathUtils.isRootIndexPath;
import static org.sonatype.nexus.repository.pypi.datastore.internal.ContentPypiPathUtils.sidecarSuffix;

/**
 * Restores PyPI assets from their blobs.
 *
 * @since 3.29
 */
@Component
@Qualifier(PyPiFormat.NAME)
public class PyPiRestoreBlobStrategy
    extends BaseRestoreBlobStrategy<DataStoreRestoreBlobData>
{
  private final RepositoryManager repositoryManager;

  @Autowired
  public PyPiRestoreBlobStrategy(
      final DryRunPrefix dryRunPrefix,
      final RepositoryManager repositoryManager)
  {
    super(dryRunPrefix);
    this.repositoryManager = requireNonNull(repositoryManager);
  }

  @Override
  protected boolean canAttemptRestore(@Nonnull final DataStoreRestoreBlobData data) {
    Repository repository = data.getRepository();
    if (repository.optionalFacet(PypiContentFacet.class).isPresent()) {
      return true;
    }
    log.warn("Skipping as PyPI Facet not found on repository: {}", repository.getName());
    return false;
  }

  @Override
  protected void createAssetFromData(final DataStoreRestoreBlobData data) throws IOException {
    PypiContentFacet contentFacet = data.getRepository().facet(PypiContentFacet.class);
    String path = data.getBlobName();
    try (InputStream inputStream = data.getBlob().getInputStream();
         TempBlob tempBlob = contentFacet.getTempBlob(inputStream, data.getBlobType())) {
      if (isIndex(path)) {
        AssetKind assetKind = isRootIndexPath(path) ? AssetKind.ROOT_INDEX : AssetKind.INDEX;
        contentFacet.saveAsset(path, assetKind.name(), tempBlob);
      }
      else if (sidecarSuffix(path).isPresent()) {
        contentFacet.saveSidecar(path, tempBlob);
      }
      else {
        contentFacet.savePackage(path, tempBlob);
      }
    }
  }

  @Override
  protected String getAssetPath(@Nonnull final DataStoreRestoreBlobData data) {
    return data.getBlobName();
  }

  @Override
  protected DataStoreRestoreBlobData createRestoreData(
      final Properties properties,
      final Blob blob,
      final BlobStore blobStore)
  {
    return new DataStoreRestoreBlobData(blob, properties, blobStore, repositoryManager);
  }

  @Override
  protected boolean isComponentRequired(final DataStoreRestoreBlobData data) {
    return !isIndex(data.getBlobName());
  }

  @Override
  public void after(final boolean updateAssets, final Repository repository) {
    // no-op
  }
}
