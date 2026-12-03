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
package org.sonatype.nexus.repository.pypi.datastore.internal;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import org.sonatype.nexus.common.app.ApplicationVersionSupport;
import org.sonatype.nexus.common.app.BaseUrlHolder;
import org.sonatype.nexus.common.collect.NestedAttributesMap;
import org.sonatype.nexus.internal.template.TemplateHelperImpl;
import org.sonatype.nexus.internal.template.VelocityEngineProvider;
import org.sonatype.nexus.repository.IllegalOperationException;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.content.AssetBlob;
import org.sonatype.nexus.repository.content.fluent.FluentAsset;
import org.sonatype.nexus.repository.pypi.datastore.PypiContentFacet;
import org.sonatype.nexus.repository.pypi.internal.PyPiIndexUtils;
import org.sonatype.nexus.repository.pypi.internal.PyPiLink;
import org.sonatype.nexus.repository.view.Content;
import org.sonatype.nexus.repository.view.payloads.TempBlob;
import org.sonatype.nexus.repository.view.payloads.TempBlobPartPayload;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.sonatype.nexus.common.hash.HashAlgorithm.MD5;
import static org.sonatype.nexus.common.hash.HashAlgorithm.SHA256;
import static org.sonatype.nexus.repository.view.Content.CONTENT_ETAG;
import static org.sonatype.nexus.repository.view.Content.CONTENT_LAST_MODIFIED;

class PyPiHostedFacetTest
{
  private final PypiContentFacet content = mock(PypiContentFacet.class);

  private PyPiHostedFacet underTest;

  @BeforeEach
  void setUp() throws Exception {
    BaseUrlHolder.set("http://localhost:8081", "/");
    Repository repository = mock(Repository.class);
    when(repository.facet(PypiContentFacet.class)).thenReturn(content);
    underTest = new PyPiHostedFacet(new TemplateHelperImpl(mock(ApplicationVersionSupport.class),
        new VelocityEngineProvider(20).getObject(), false));
    underTest.attach(repository);
  }

  @AfterEach
  void tearDown() {
    BaseUrlHolder.unset();
  }

  @Test
  void projectPageListsDistributionsWithoutTouchingBlobsOrStoringAnything() throws Exception {
    FluentAsset wheel = asset("/packages/nxdemo-pkg/1.0/nxdemo_pkg-1.0-py3-none-any.whl", "aa11", ">=3.8");
    FluentAsset sdist = asset("/packages/nxdemo-pkg/1.1/nxdemo_pkg-1.1.tar.gz", null, "");
    List<FluentAsset> assets = List.of(sdist, wheel);
    when(content.distributions("nxdemo-pkg")).thenReturn(assets);

    Content page = underTest.getIndex("NxDemo.Pkg");

    assertThat(PyPiIndexUtils.extractLinksFromIndex(page.openInputStream()), equalTo(List.of(
        new PyPiLink("nxdemo_pkg-1.0-py3-none-any.whl",
            "../../packages/nxdemo-pkg/1.0/nxdemo_pkg-1.0-py3-none-any.whl#sha256=aa11",
            Map.of("data-requires-python", ">=3.8")),
        new PyPiLink("nxdemo_pkg-1.1.tar.gz", "../../packages/nxdemo-pkg/1.1/nxdemo_pkg-1.1.tar.gz#sha256=00ff"))));
    verify(wheel, never()).blob();
    verify(content, never()).saveAsset(anyString(), anyString(), any());
  }

  @Test
  void pageValidatorsChangeWhenAFileIsRemoved() throws Exception {
    FluentAsset older = asset("/packages/p/1.0/p-1.0.tar.gz", "aa", "");
    FluentAsset newer = asset("/packages/p/1.1/p-1.1.tar.gz", "bb", "");
    List<FluentAsset> both = List.of(older, newer);
    List<FluentAsset> afterDelete = List.of(older);
    when(content.distributions("p")).thenReturn(both, afterDelete);

    Content before = underTest.getIndex("p");
    Content after = underTest.getIndex("p");

    assertThat(before.getAttributes().get(CONTENT_LAST_MODIFIED), nullValue());
    assertThat(after.getAttributes().get(CONTENT_LAST_MODIFIED), nullValue());
    assertThat(before.getAttributes().get(CONTENT_ETAG), notNullValue());
    assertThat(after.getAttributes().get(CONTENT_ETAG), not(equalTo(before.getAttributes().get(CONTENT_ETAG))));
  }

  @Test
  void projectWithoutDistributionsHasNoPage() {
    when(content.distributions("gone")).thenReturn(List.of());

    assertThat(underTest.getIndex("gone"), nullValue());
  }

  @Test
  void rootPageListsTheProjectsWithDistributions() throws Exception {
    when(content.projectNames()).thenReturn(List.of("a", "b"));

    Content root = underTest.getRootIndex();

    assertThat(PyPiIndexUtils.extractLinksFromIndex(root.openInputStream()),
        equalTo(List.of(new PyPiLink("a", "a/"), new PyPiLink("b", "b/"))));
    assertThat(root.getAttributes().get(CONTENT_ETAG), notNullValue());
  }

  @Test
  void uploadsWithUnsafeCoordinatesAreRejectedBeforeAnythingIsStored() {
    for (Consumer<Map<String, String>> tamper : List.<Consumer<Map<String, String>>>of(
        attributes -> attributes.put("name", "../evil"),
        attributes -> attributes.put("version", "1.0/../../x"))) {
      Map<String, String> attributes = new HashMap<>(Map.of("name", "sample", "version", "1.0"));
      tamper.accept(attributes);
      TempBlob tempBlob = mock(TempBlob.class);

      assertThrows(IllegalOperationException.class, () -> underTest.upload("sample-1.0.tar.gz", attributes,
          new TempBlobPartPayload("content", false, "sample-1.0.tar.gz", null, tempBlob)));
      verify(tempBlob).close();
    }
    TempBlob tempBlob = mock(TempBlob.class);
    assertThrows(IllegalOperationException.class, () -> underTest.upload("../../sample-1.0.tar.gz",
        Map.of("name", "sample", "version", "1.0"),
        new TempBlobPartPayload("content", false, "x", null, tempBlob)));
    verify(content, never()).putWheel(anyString(), any(), any(), anyString());
  }

  private static FluentAsset asset(final String path, final String sha256, final String requiresPython) {
    FluentAsset asset = mock(FluentAsset.class);
    when(asset.path()).thenReturn(path);
    when(asset.kind()).thenReturn("PACKAGE");
    Map<String, Object> pypi = new HashMap<>();
    if (!requiresPython.isEmpty()) {
      pypi.put("requires_python", requiresPython);
    }
    if (sha256 != null) {
      pypi.put("sha256", sha256);
    }
    when(asset.attributes()).thenReturn(new NestedAttributesMap("attributes", new HashMap<>(Map.of("pypi", pypi))));
    AssetBlob blob = mock(AssetBlob.class);
    when(blob.checksums()).thenReturn(Map.of(SHA256.name(), "00ff", MD5.name(), "11ee"));
    when(asset.blob()).thenReturn(Optional.of(blob));
    return asset;
  }
}
