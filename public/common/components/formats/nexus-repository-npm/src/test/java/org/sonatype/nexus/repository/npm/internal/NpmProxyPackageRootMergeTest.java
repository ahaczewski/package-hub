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
package org.sonatype.nexus.repository.npm.internal;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;

import org.sonatype.nexus.common.collect.NestedAttributesMap;

import org.junit.jupiter.api.Test;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.sameInstance;

class NpmProxyPackageRootMergeTest
{
  private final NestedAttributesMap cached = root("""
      {"name":"pkg","dist-tags":{"latest":"1.2.4","beta":"1.2.3"},
       "versions":{"1.2.2":{},"1.2.3":{},"1.2.4":{}}}""");

  private final NestedAttributesMap remote = root("""
      {"name":"pkg","dist-tags":{"latest":"1.2.2"},"versions":{"1.2.2":{}}}""");

  @Test
  void removedVersionsStayOnlyWhileTheirTarballsAreCached() {
    NestedAttributesMap merged = NpmMetadataUtils.mergePackageRoots(remote, cached, List.of("1.2.3"));

    assertThat(merged.child("versions").keys(), containsInAnyOrder("1.2.2", "1.2.3"));
  }

  @Test
  void theRegistryDecidesTheTags() {
    NestedAttributesMap merged = NpmMetadataUtils.mergePackageRoots(remote, cached, List.of("1.2.3"));

    assertThat(merged.child("dist-tags").backing(), equalTo(Map.of("latest", "1.2.2")));
  }

  @Test
  void withNothingCachedTheRegistryRootIsUsedAsIs() {
    assertThat(NpmMetadataUtils.mergePackageRoots(remote, cached, List.of()), sameInstance(remote));
  }

  private static NestedAttributesMap root(final String json) {
    try {
      return NpmJsonUtils.parse(NpmJsonUtils.supplier(json.getBytes(UTF_8)));
    }
    catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
