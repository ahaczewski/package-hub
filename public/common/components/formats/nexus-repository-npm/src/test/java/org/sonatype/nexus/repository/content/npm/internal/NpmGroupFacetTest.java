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

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.sonatype.nexus.common.collect.NestedAttributesMap;
import org.sonatype.nexus.common.event.EventManager;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.Type;
import org.sonatype.nexus.repository.cache.CacheController;
import org.sonatype.nexus.repository.cache.RepositoryCacheInvalidationService;
import org.sonatype.nexus.repository.config.Configuration;
import org.sonatype.nexus.repository.content.Asset;
import org.sonatype.nexus.repository.content.event.asset.AssetCreatedEvent;
import org.sonatype.nexus.repository.content.event.asset.AssetDeletedEvent;
import org.sonatype.nexus.repository.content.fluent.FluentAsset;
import org.sonatype.nexus.repository.content.npm.NpmContentFacet;
import org.sonatype.nexus.repository.manager.RepositoryManager;
import org.sonatype.nexus.repository.types.GroupType;
import org.sonatype.nexus.repository.types.HostedType;
import org.sonatype.nexus.repository.view.Content;
import org.sonatype.nexus.repository.view.payloads.BytesPayload;
import org.sonatype.nexus.validation.ConstraintViolationFactory;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.equalTo;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NpmGroupFacetTest
{
  private final Repository groupRepository = mock(Repository.class);

  private final NpmContentFacet content = mock(NpmContentFacet.class, RETURNS_DEEP_STUBS);

  private final FluentAsset cachedPackageRoot = mock(FluentAsset.class);

  private NpmGroupFacet underTest;

  @BeforeEach
  void setUp() throws Exception {
    when(groupRepository.getName()).thenReturn("npm-group");
    when(groupRepository.facet(NpmContentFacet.class)).thenReturn(content);
    when(content.assets().path("/@scope/pkg").find()).thenReturn(Optional.of(cachedPackageRoot));
    NpmGroupFacet facet = new NpmGroupFacet(mock(RepositoryManager.class), mock(ConstraintViolationFactory.class),
        mock(Type.class), mock(RepositoryCacheInvalidationService.class));
    facet.attach(groupRepository);
    facet.installDependencies(mock(EventManager.class));
    ReflectionTestUtils.setField(facet, "cacheController", new CacheController(-1, null));
    underTest = spy(facet);
  }

  @Test
  void theFirstMemberWinsVersionsAndTags() throws Exception {
    Content hosted = packageRoot("""
        {"name":"pkg","dist-tags":{"latest":"2.0.0"},
         "versions":{"1.0.0":{"description":"hosted"},"2.0.0":{"description":"hosted"}}}""");
    Content proxy = packageRoot("""
        {"name":"pkg","dist-tags":{"latest":"1.0.0","next":"3.0.0-rc.1"},
         "versions":{"0.9.0":{"description":"proxy"},"1.0.0":{"description":"proxy"},
                     "3.0.0-rc.1":{"description":"proxy"}}}""");

    NestedAttributesMap merged = NpmGroupFacet.merge(List.of(hosted, proxy));

    assertThat(merged.child("versions").keys(), containsInAnyOrder("0.9.0", "1.0.0", "2.0.0", "3.0.0-rc.1"));
    assertThat(merged.child("versions").child("1.0.0").get("description"), equalTo("hosted"));
    assertThat(merged.child("dist-tags").get("latest"), equalTo("2.0.0"));
    assertThat(merged.child("dist-tags").get("next"), equalTo("3.0.0-rc.1"));
  }

  @Test
  void latestIsTheNewestVersionOfAnyMember() throws Exception {
    Content hosted = packageRoot("""
        {"name":"pkg","dist-tags":{"latest":"1.2.0"},"versions":{"1.2.0":{"description":"hosted"}}}""");
    Content proxy = packageRoot("""
        {"name":"pkg","dist-tags":{"latest":"9.0.0"},"versions":{"9.0.0":{"description":"proxy"}}}""");

    NestedAttributesMap merged = NpmGroupFacet.merge(List.of(hosted, proxy));

    assertThat(merged.child("dist-tags").get("latest"), equalTo("9.0.0"));
  }

  @Test
  void aSingleMemberIsServedAsIs() throws Exception {
    NestedAttributesMap merged = NpmGroupFacet.merge(List.of(packageRoot("""
        {"name":"pkg","dist-tags":{"latest":"1.0.0"},"versions":{"1.0.0":{}}}""")));

    assertThat(merged.child("versions").keys(), containsInAnyOrder("1.0.0"));
  }

  @Test
  void assetsBelongToTheirPackageRoot() {
    assertThat(NpmGroupFacet.packagePath("/pkg"), equalTo("/pkg"));
    assertThat(NpmGroupFacet.packagePath("/pkg/-/pkg-1.0.0.tgz"), equalTo("/pkg"));
    assertThat(NpmGroupFacet.packagePath("/@scope/pkg"), equalTo("/@scope/pkg"));
    assertThat(NpmGroupFacet.packagePath("/@scope/pkg/-/pkg-1.0.0.tgz"), equalTo("/@scope/pkg"));
  }

  @Test
  void onlyGroupsWithProxyMembersCacheMergedPackageRoots() {
    doReturn(List.of()).when(underTest).proxyMembers();
    assertThat(underTest.startMerge().cache(), equalTo(false));

    doReturn(List.of(proxy(1440))).when(underTest).proxyMembers();
    assertThat(underTest.startMerge().cache(), equalTo(true));

    doReturn(List.of(proxy(1440), proxy(0))).when(underTest).proxyMembers();
    assertThat(underTest.startMerge().cache(), equalTo(false));
  }

  @Test
  void aMemberTarballChangeDropsTheCachedPackageRoot() {
    Repository hosted = repository("npm-hosted");
    doReturn(List.of(hosted)).when(underTest).transitiveMembers();

    underTest.onAssetCreatedEvent(assetCreated(hosted, "/@scope/pkg", "PACKAGE_ROOT"));

    verify(cachedPackageRoot).delete();
  }

  @Test
  void aMemberTarballDeletionDropsTheCachedPackageRoot() {
    Repository hosted = repository("npm-hosted");
    doReturn(List.of(hosted)).when(underTest).transitiveMembers();
    Asset tarball = asset("/@scope/pkg/-/pkg-1.0.0.tgz", "TARBALL");
    AssetDeletedEvent event = mock(AssetDeletedEvent.class);
    when(event.getRepository()).thenReturn(Optional.of(hosted));
    when(event.getAsset()).thenReturn(tarball);

    underTest.onAssetDeletedEvent(event);

    verify(cachedPackageRoot).delete();
  }

  @Test
  void cachingATarballOrANestedMergeKeepsTheCachedPackageRoot() {
    Repository proxy = repository("npm-proxy");
    Repository nested = repository("npm-nested");
    when(nested.getType()).thenReturn(new GroupType());
    doReturn(List.of(proxy, nested)).when(underTest).transitiveMembers();

    underTest.onAssetCreatedEvent(assetCreated(proxy, "/@scope/pkg/-/pkg-1.0.0.tgz", "TARBALL"));
    underTest.onAssetCreatedEvent(assetCreated(nested, "/@scope/pkg", "PACKAGE_ROOT"));

    verify(cachedPackageRoot, never()).delete();
  }

  @Test
  void changesOutsideTheGroupKeepTheCachedPackageRoot() {
    doReturn(List.of(repository("npm-hosted"))).when(underTest).transitiveMembers();

    underTest.onAssetCreatedEvent(assetCreated(repository("elsewhere"), "/@scope/pkg", "PACKAGE_ROOT"));

    verify(cachedPackageRoot, never()).delete();
  }

  private static Content packageRoot(final String json) {
    return new Content(new BytesPayload(json.getBytes(UTF_8), "application/json"));
  }

  private static Repository repository(final String name) {
    Repository repository = mock(Repository.class);
    when(repository.getName()).thenReturn(name);
    when(repository.getType()).thenReturn(new HostedType());
    return repository;
  }

  private static Repository proxy(final int metadataMaxAge) {
    Configuration configuration = mock(Configuration.class);
    when(configuration.attributes("proxy"))
        .thenReturn(new NestedAttributesMap("proxy", new HashMap<>(Map.of("metadataMaxAge", metadataMaxAge))));
    Repository repository = mock(Repository.class);
    when(repository.getConfiguration()).thenReturn(configuration);
    return repository;
  }

  private static Asset asset(final String path, final String kind) {
    Asset asset = mock(Asset.class);
    when(asset.path()).thenReturn(path);
    when(asset.kind()).thenReturn(kind);
    return asset;
  }

  private static AssetCreatedEvent assetCreated(final Repository repository, final String path, final String kind) {
    Asset asset = asset(path, kind);
    AssetCreatedEvent event = mock(AssetCreatedEvent.class);
    when(event.getRepository()).thenReturn(Optional.of(repository));
    when(event.getAsset()).thenReturn(asset);
    return event;
  }
}
