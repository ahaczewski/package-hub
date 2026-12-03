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
import java.util.Map;

import org.sonatype.nexus.common.collect.NestedAttributesMap;
import org.sonatype.nexus.common.hash.HashAlgorithm;
import org.sonatype.nexus.repository.config.WritePolicy;
import org.sonatype.nexus.repository.content.Asset;
import org.sonatype.nexus.repository.content.fluent.FluentAsset;
import org.sonatype.nexus.repository.content.fluent.FluentComponent;
import org.sonatype.nexus.repository.content.store.FormatStoreManager;
import org.sonatype.nexus.repository.view.payloads.TempBlob;

import com.google.common.hash.HashCode;
import org.junit.jupiter.api.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

class PypiContentFacetImplTest
{
  private final PypiContentFacetImpl underTest = spy(new PypiContentFacetImpl(mock(FormatStoreManager.class)));

  @Test
  void writePolicyOnlyGuardsDistributionFiles() {
    for (WritePolicy configured : WritePolicy.values()) {
      PypiContentFacetImpl facet = new PypiContentFacetImpl(mock(FormatStoreManager.class))
      {
        @Override
        protected WritePolicy getConfiguredWritePolicy() {
          return configured;
        }
      };

      for (String kind : new String[]{"PACKAGE", "PACKAGE_SIGNATURE", "PACKAGE_METADATA"}) {
        assertThat(kind, facet.writePolicy(asset(kind)), equalTo(configured));
      }
      for (String kind : new String[]{"INDEX", "ROOT_INDEX"}) {
        assertThat(kind, facet.writePolicy(asset(kind)), equalTo(WritePolicy.ALLOW));
      }
    }
  }

  @Test
  void storesUploadsWithoutSummary() {
    FluentComponent component = mock(FluentComponent.class);
    NestedAttributesMap componentAttributes = new NestedAttributesMap("attributes", new HashMap<>());
    when(component.attributes()).thenReturn(componentAttributes);
    FluentAsset asset = mock(FluentAsset.class);
    when(asset.attributes()).thenReturn(new NestedAttributesMap("attributes", new HashMap<>()));
    doReturn(component).when(underTest).findOrCreateComponent("NxDemo.Pkg", "1.0", "nxdemo-pkg");
    doReturn(asset).when(underTest)
        .saveAsset(eq("/packages/nxdemo-pkg/1.0/nxdemo_pkg-1.0.tar.gz"), eq(component), eq("PACKAGE"), any());

    TempBlob tempBlob = mock(TempBlob.class);
    when(tempBlob.getHashes()).thenReturn(Map.of(HashAlgorithm.SHA256, HashCode.fromString("aa11")));

    FluentAsset stored = underTest.putWheel("nxdemo_pkg-1.0.tar.gz", Map.of("name", "NxDemo.Pkg", "version", "1.0"),
        tempBlob, "NxDemo.Pkg");

    assertThat(stored, equalTo(asset));
    @SuppressWarnings("rawtypes")
    org.mockito.ArgumentCaptor<Map> pypi = org.mockito.ArgumentCaptor.forClass(Map.class);
    org.mockito.Mockito.verify(component, org.mockito.Mockito.atLeastOnce()).withAttribute(anyString(), pypi.capture());
    assertThat(pypi.getValue().get("version"), equalTo("1.0"));
    assertThat(pypi.getValue().containsKey("summary"), equalTo(false));
    org.mockito.Mockito.verify(asset).withAttribute("pypi", Map.of("sha256", "aa11"));
  }

  private static Asset asset(final String kind) {
    Asset asset = mock(Asset.class);
    when(asset.kind()).thenReturn(kind);
    when(asset.path()).thenReturn("/x");
    return asset;
  }
}
