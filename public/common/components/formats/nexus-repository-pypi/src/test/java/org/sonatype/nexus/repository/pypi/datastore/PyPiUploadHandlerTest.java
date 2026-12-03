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

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.pypi.datastore.internal.PyPiHostedFacet;

import org.sonatype.nexus.repository.security.ContentPermissionChecker;
import org.sonatype.nexus.repository.security.VariableResolverAdapter;
import org.sonatype.nexus.repository.upload.AssetUpload;
import org.sonatype.nexus.repository.upload.ComponentUpload;
import org.sonatype.nexus.repository.upload.UploadResponse;
import org.sonatype.nexus.repository.view.PartPayload;
import org.sonatype.nexus.repository.view.payloads.TempBlob;
import org.sonatype.nexus.rest.ValidationErrorsException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PyPiUploadHandlerTest
{
  private final Repository repository = mock(Repository.class);

  private final PyPiHostedFacet hosted = mock(PyPiHostedFacet.class);

  private final TempBlob tempBlob = mock(TempBlob.class);

  private PyPiUploadHandler underTest;

  @BeforeEach
  void setUp() throws Exception {
    PypiContentFacet content = mock(PypiContentFacet.class);
    when(repository.getName()).thenReturn("pypi-hosted");
    when(repository.facet(PyPiHostedFacet.class)).thenReturn(hosted);
    when(repository.facet(PypiContentFacet.class)).thenReturn(content);
    when(content.getTempBlob(any(PartPayload.class))).thenReturn(tempBlob);
    when(hosted.createPackagePath(anyString(), anyString(), anyString())).thenAnswer(
        i -> "/packages/" + i.getArgument(0) + "/" + i.getArgument(1) + "/" + i.getArgument(2));
    underTest = spy(new PyPiUploadHandler(mock(ContentPermissionChecker.class), mock(VariableResolverAdapter.class),
        Set.of()));
    doNothing().when(underTest).ensurePermitted(anyString(), anyString(), anyString(), anyMap());
  }

  @Test
  void uploadsWithoutSummaryAreStored() throws Exception {
    when(hosted.extractMetadata(tempBlob)).thenReturn(Map.of("name", "sample", "version", "1.0"));

    UploadResponse response = underTest.handle(repository, upload("sample-1.0.tar.gz"));

    assertThat(response.getAssetPaths(), equalTo(List.of("/packages/sample/1.0/sample-1.0.tar.gz")));
    verify(hosted).upload(eq("sample-1.0.tar.gz"), eq(Map.of("name", "sample", "version", "1.0")), any());
    verify(tempBlob).close();
  }

  @Test
  void unsafeCoordinatesAreRejectedBeforeThePermissionCheck() throws Exception {
    for (Map<String, String> metadata : List.of(
        Map.of("name", "../sample", "version", "1.0"),
        Map.of("name", "sample", "version", "../1.0"))) {
      when(hosted.extractMetadata(tempBlob)).thenReturn(metadata);
      assertThrows(ValidationErrorsException.class, () -> underTest.handle(repository, upload("sample-1.0.tar.gz")));
    }
    when(hosted.extractMetadata(tempBlob)).thenReturn(Map.of("name", "sample", "version", "1.0"));
    assertThrows(ValidationErrorsException.class, () -> underTest.handle(repository, upload("../sample-1.0.tar.gz")));

    verify(underTest, never()).ensurePermitted(anyString(), anyString(), anyString(), anyMap());
    verify(hosted, never()).upload(anyString(), anyMap(), any());
  }

  private static ComponentUpload upload(final String filename) {
    PartPayload payload = mock(PartPayload.class);
    when(payload.getName()).thenReturn(filename);
    AssetUpload asset = new AssetUpload();
    asset.setPayload(payload);
    ComponentUpload upload = new ComponentUpload();
    upload.setAssetUploads(List.of(asset));
    return upload;
  }
}
