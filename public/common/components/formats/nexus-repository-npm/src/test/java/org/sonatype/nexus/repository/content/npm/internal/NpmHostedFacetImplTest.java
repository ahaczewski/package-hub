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
package org.sonatype.nexus.repository.content.npm.internal;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;

import org.sonatype.nexus.common.collect.NestedAttributesMap;
import org.sonatype.nexus.common.hash.HashAlgorithm;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.config.Configuration;
import org.sonatype.nexus.repository.content.fluent.FluentAsset;
import org.sonatype.nexus.repository.content.npm.NpmContentFacet;
import org.sonatype.nexus.repository.npm.internal.NpmJsonUtils;
import org.sonatype.nexus.repository.npm.internal.NpmPackageId;
import org.sonatype.nexus.repository.npm.internal.NpmPackageParser;
import org.sonatype.nexus.repository.npm.internal.NpmPublishRequest;
import org.sonatype.nexus.repository.view.Content;
import org.sonatype.nexus.repository.view.Payload;
import org.sonatype.nexus.repository.view.payloads.StringPayload;
import org.sonatype.nexus.repository.view.payloads.TempBlob;

import com.google.common.hash.HashCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Answers.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NpmHostedFacetImplTest
{
  private static final NpmPackageId PKG = NpmPackageId.parse("pkg");

  private static final String SHASUM = "da39a3ee5e6b4b0d3255bfef95601890afd80709";

  private final NpmContentFacet content = mock(NpmContentFacet.class, RETURNS_DEEP_STUBS);

  private final AtomicReference<String> storedRoot = new AtomicReference<>();

  private final NpmHostedFacetImpl underTest =
      new NpmHostedFacetImpl(mock(NpmRequestParser.class), mock(NpmPackageParser.class));

  @BeforeEach
  void setUp() throws Exception {
    Configuration configuration = mock(Configuration.class);
    when(configuration.attributes("storage"))
        .thenReturn(new NestedAttributesMap("storage", Map.of("writePolicy", "ALLOW_ONCE")));
    Repository repository = mock(Repository.class);
    when(repository.getName()).thenReturn("hosted");
    when(repository.getConfiguration()).thenReturn(configuration);
    when(repository.facet(NpmContentFacet.class)).thenReturn(content);
    underTest.attach(repository);

    when(content.assets().path(any()).find()).thenReturn(Optional.empty());
    when(content.components().versions(any(), any())).thenReturn(List.of());
    when(content.get(PKG)).thenAnswer(call -> {
      String root = storedRoot.get();
      Thread.sleep(5); // widens the gap between reading and writing the package root
      return Optional.ofNullable(root).map(json -> new Content(new StringPayload(json, "application/json")));
    });
    when(content.put(eq(PKG), any(Payload.class))).thenAnswer(call -> {
      try (InputStream in = call.getArgument(1, Payload.class).openInputStream()) {
        storedRoot.set(new String(in.readAllBytes(), UTF_8));
      }
      return mock(FluentAsset.class);
    });
  }

  @Test
  void concurrentChangesOfAPackageAreAllKept() throws Exception {
    underTest.putPackageRoot(PKG, null, root("0.0.0", "{}"));
    ExecutorService threads = Executors.newFixedThreadPool(8);
    List<Future<?>> changes = new ArrayList<>();
    for (int i = 1; i <= 8; i++) {
      String version = "1.0." + i;
      changes.add(threads.submit(() -> {
        underTest.putPackageRoot(PKG, null, root(version, "{}"));
        underTest.updateDistTags(PKG, "tag-" + version, version);
        return null;
      }));
    }
    for (Future<?> change : changes) {
      change.get();
    }
    threads.shutdown();

    assertThat(stored().child("versions").keys(), hasSize(9));
    assertThat(stored().child("dist-tags").keys(), hasSize(8));
  }

  @Test
  void aRefusedPublishLeavesNoTarballBehind() throws Exception {
    underTest.putPackageRoot(PKG, null, root("1.0.0", "{}"));

    assertThrows(IllegalArgumentException.class, () -> underTest.putPublishRequest(PKG, "99", publish("1.1.0", SHASUM)));

    verify(content, never()).put(eq(PKG), eq("1.1.0"), any(), any(TempBlob.class));
  }

  @Test
  void aPublishThatCannotBeListedLeavesNoTarballBehind() throws Exception {
    when(content.put(eq(PKG), any(Payload.class))).thenThrow(new IOException("disk full"));

    assertThrows(IOException.class, () -> underTest.putPublishRequest(PKG, null, publish("1.0.0", SHASUM)));

    verify(content).delete(PKG, "1.0.0");
  }

  @Test
  void aVersionCannotBePublishedInPlaceOfAnother() throws Exception {
    NestedAttributesMap root = root("3.0.0", "{}");
    Object version = root.child("versions").remove("3.0.0");
    root.child("versions").set("1.0.0", version);
    root.child("_attachments").child("pkg-3.0.0.tgz").set("data", "blob");

    assertThrows(IllegalArgumentException.class,
        () -> underTest.putPublishRequest(PKG, null, new NpmPublishRequest(root, Map.of("blob", tarball()))));
  }

  @Test
  void aTarballThatDoesNotMatchItsShasumIsRefused() {
    assertThrows(IllegalArgumentException.class,
        () -> underTest.putPublishRequest(PKG, null, publish("1.0.0", "0".repeat(40))));
  }

  @Test
  void aPublishForAnotherPackageIsRefused() {
    assertThrows(IllegalArgumentException.class,
        () -> underTest.putPublishRequest(NpmPackageId.parse("other"), null, publish("1.0.0", SHASUM)));
  }

  @Test
  void aPublishedVersionCanOnlyBeDeprecated() throws Exception {
    underTest.putPackageRoot(PKG, null, root("1.0.0", "{\"a\":\"1\"}"));
    NestedAttributesMap change = root("1.0.0", "{\"evil\":\"1\"}");
    change.child("versions").child("1.0.0").set("deprecated", "use 2.0.0");

    underTest.putPublishRequest(PKG, null, new NpmPublishRequest(change, Map.of()));

    NestedAttributesMap version = stored().child("versions").child("1.0.0");
    assertThat(version.child("dependencies").backing(), is(Map.of("a", "1")));
    assertThat(version.get("deprecated"), is("use 2.0.0"));
  }

  private NestedAttributesMap stored() throws Exception {
    return json(storedRoot.get());
  }

  private static NpmPublishRequest publish(final String version, final String shasum) throws Exception {
    NestedAttributesMap root = root(version, "{}");
    root.child("versions").child(version).child("dist").set("shasum", shasum);
    root.child("_attachments").child("pkg-" + version + ".tgz").set("data", "blob");
    return new NpmPublishRequest(root, Map.of("blob", tarball()));
  }

  private static TempBlob tarball() {
    TempBlob tarball = mock(TempBlob.class);
    when(tarball.getHashes()).thenReturn(Map.of(HashAlgorithm.SHA1, HashCode.fromString(SHASUM)));
    return tarball;
  }

  private static NestedAttributesMap root(final String version, final String dependencies) throws Exception {
    return json("""
        {"name":"pkg","versions":{"%1$s":{"name":"pkg","version":"%1$s","dependencies":%2$s,
        "dist":{"tarball":"http://localhost/pkg/-/pkg-%1$s.tgz"}}}}""".formatted(version, dependencies));
  }

  private static NestedAttributesMap json(final String json) throws Exception {
    return NpmJsonUtils.parse(() -> new ByteArrayInputStream(json.getBytes(UTF_8)));
  }
}
