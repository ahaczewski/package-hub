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

import java.io.ByteArrayInputStream;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;

import org.sonatype.nexus.blobstore.api.Blob;
import org.sonatype.nexus.blobstore.api.BlobAttributes;
import org.sonatype.nexus.blobstore.api.BlobId;
import org.sonatype.nexus.blobstore.api.BlobMetrics;
import org.sonatype.nexus.blobstore.api.BlobStore;
import org.sonatype.nexus.blobstore.api.BlobStoreConfiguration;
import org.sonatype.nexus.common.log.DryRunPrefix;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.config.Configuration;
import org.sonatype.nexus.repository.content.facet.ContentFacet;
import org.sonatype.nexus.repository.content.fluent.FluentAssetBuilder;
import org.sonatype.nexus.repository.content.fluent.FluentAssets;
import org.sonatype.nexus.repository.content.handlers.LastDownloadedAttributeHandler;
import org.sonatype.nexus.repository.manager.RepositoryManager;
import org.sonatype.nexus.repository.pypi.datastore.PypiContentFacet;
import org.sonatype.nexus.repository.view.payloads.TempBlob;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.sonatype.nexus.blobstore.api.BlobAttributesConstants.HEADER_PREFIX;
import static org.sonatype.nexus.blobstore.api.BlobStore.BLOB_NAME_HEADER;
import static org.sonatype.nexus.blobstore.api.BlobStore.CONTENT_TYPE_HEADER;
import static org.sonatype.nexus.blobstore.api.BlobStore.REPO_NAME_HEADER;
import static org.sonatype.nexus.repository.config.ConfigurationConstants.BLOB_STORE_NAME;
import static org.sonatype.nexus.repository.config.ConfigurationConstants.STORAGE;

@RunWith(MockitoJUnitRunner.Silent.class)
public class PyPiRestoreBlobStrategyTest
{
  private static final String PACKAGE = "/packages/sample/1.0/sample-1.0-py3-none-any.whl";

  @Mock
  private PypiContentFacet contentFacet;

  @Mock
  private RepositoryManager repositoryManager;

  @Mock
  private Repository repository;

  @Mock
  private Blob blob;

  @Mock
  private BlobStore blobStore;

  @Mock
  private TempBlob tempBlob;

  private PyPiRestoreBlobStrategy underTest;

  @Before
  public void setup() throws Exception {
    when(repositoryManager.get("pypi-hosted")).thenReturn(repository);
    Configuration configuration = mock(Configuration.class);
    when(repository.getConfiguration()).thenReturn(configuration);
    when(configuration.getAttributes()).thenReturn(Map.of(STORAGE, Map.of(BLOB_STORE_NAME, "default")));
    when(repository.optionalFacet(PypiContentFacet.class)).thenReturn(Optional.of(contentFacet));
    when(repository.facet(PypiContentFacet.class)).thenReturn(contentFacet);
    when(repository.facet(ContentFacet.class)).thenReturn(contentFacet);

    FluentAssets assets = mock(FluentAssets.class);
    FluentAssetBuilder assetBuilder = mock(FluentAssetBuilder.class);
    when(contentFacet.assets()).thenReturn(assets);
    when(assets.path(anyString())).thenReturn(assetBuilder);
    when(assetBuilder.find()).thenReturn(Optional.empty());
    when(contentFacet.getTempBlob(any(), any())).thenReturn(tempBlob);

    BlobId blobId = mock(BlobId.class);
    when(blob.getId()).thenReturn(blobId);
    when(blob.getMetrics()).thenReturn(mock(BlobMetrics.class));
    when(blob.getInputStream()).thenAnswer(i -> new ByteArrayInputStream(new byte[0]));
    BlobStoreConfiguration blobStoreConfiguration = mock(BlobStoreConfiguration.class);
    when(blobStoreConfiguration.getName()).thenReturn("default");
    when(blobStore.getBlobStoreConfiguration()).thenReturn(blobStoreConfiguration);
    when(blobStore.getBlobAttributes(blobId)).thenReturn(mock(BlobAttributes.class));

    underTest = new PyPiRestoreBlobStrategy(new DryRunPrefix("DRY RUN"), repositoryManager);
    underTest.injectDependencies(mock(LastDownloadedAttributeHandler.class));
  }

  @Test
  public void restoresEachKindOfAssetThroughItsOwnStoragePath() throws Exception {
    restore(PACKAGE);
    restore(PACKAGE + ".asc");
    restore(PACKAGE + ".metadata");
    restore("/simple/sample/");
    restore("/simple/");

    verify(contentFacet).savePackage(PACKAGE, tempBlob);
    verify(contentFacet).saveSidecar(PACKAGE + ".asc", tempBlob);
    verify(contentFacet).saveSidecar(PACKAGE + ".metadata", tempBlob);
    verify(contentFacet).saveAsset("/simple/sample/", "INDEX", tempBlob);
    verify(contentFacet).saveAsset("/simple/", "ROOT_INDEX", tempBlob);
  }

  @Test
  public void skipsRepositoriesWithoutPyPiContent() {
    when(repository.optionalFacet(PypiContentFacet.class)).thenReturn(Optional.empty());

    restore(PACKAGE);

    verifyNoMoreInteractions(contentFacet);
  }

  private void restore(final String path) {
    Properties properties = new Properties();
    properties.put(HEADER_PREFIX + REPO_NAME_HEADER, "pypi-hosted");
    properties.put(HEADER_PREFIX + BLOB_NAME_HEADER, path);
    properties.put(HEADER_PREFIX + CONTENT_TYPE_HEADER, "application/octet-stream");
    underTest.restore(properties, blob, blobStore, false);
  }
}
