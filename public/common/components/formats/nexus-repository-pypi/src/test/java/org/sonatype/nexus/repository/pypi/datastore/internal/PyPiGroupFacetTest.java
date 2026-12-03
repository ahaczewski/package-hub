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

import org.sonatype.nexus.common.collect.NestedAttributesMap;
import org.sonatype.nexus.common.event.EventManager;

import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.Type;
import org.sonatype.nexus.repository.cache.CacheController;
import org.sonatype.nexus.distributed.event.service.api.common.RepositoryCacheInvalidationEvent;
import org.sonatype.nexus.repository.cache.RepositoryCacheInvalidationService;
import org.sonatype.nexus.repository.content.Asset;
import org.sonatype.nexus.repository.content.event.asset.AssetCreatedEvent;
import org.sonatype.nexus.repository.content.event.asset.AssetPurgedEvent;
import org.sonatype.nexus.repository.content.event.asset.AssetRestoredEvent;
import org.sonatype.nexus.repository.content.Component;
import org.sonatype.nexus.repository.content.event.component.ComponentPurgedEvent;
import org.sonatype.nexus.repository.content.event.component.ComponentRestoredEvent;
import org.sonatype.nexus.repository.content.fluent.FluentAsset;
import org.sonatype.nexus.common.stateguard.InvalidStateException;
import org.sonatype.nexus.repository.config.Configuration;
import org.sonatype.nexus.repository.group.GroupFacet;
import org.sonatype.nexus.repository.manager.RepositoryManager;
import org.sonatype.nexus.repository.pypi.datastore.PypiContentFacet;
import org.sonatype.nexus.repository.view.Content;
import org.sonatype.nexus.validation.ConstraintViolationFactory;

import org.joda.time.DateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PyPiGroupFacetTest
{
  private final Repository underTestRepository = mock(Repository.class);

  private final PypiContentFacet content = mock(PypiContentFacet.class);

  private final FluentAsset cachedProject = mock(FluentAsset.class);

  private final FluentAsset cachedRoot = mock(FluentAsset.class);

  private final EventManager eventManager = mock(EventManager.class);

  private final RepositoryManager repositoryManager = mock(RepositoryManager.class);

  private static final String PROJECT = "/simple/nxdemo-pkg/";

  private PyPiGroupFacet underTest;

  @BeforeEach
  void setUp() throws Exception {
    when(underTestRepository.facet(PypiContentFacet.class)).thenReturn(content);
    when(content.getAsset("/simple/nxdemo-pkg/")).thenReturn(Optional.of(cachedProject));
    when(content.getAsset("/simple/")).thenReturn(Optional.of(cachedRoot));
    underTest = new PyPiGroupFacet(repositoryManager, mock(ConstraintViolationFactory.class),
        mock(Type.class), mock(RepositoryCacheInvalidationService.class));
    underTest.attach(underTestRepository);
    underTest.installDependencies(eventManager);
    ReflectionTestUtils.setField(underTest, "cacheController", new CacheController(-1, null));
  }

  @Test
  void hostedDistributionChangesDropTheProjectAndRootPages() {
    underTest.invalidateCache(member("hosted"), asset("/packages/nxdemo-pkg/1.0/nxdemo_pkg-1.0.tar.gz", "PACKAGE"));
    underTest.invalidateCache(member("hosted"),
        asset("/packages/nxdemo-pkg/1.0/nxdemo_pkg-1.0.tar.gz.asc", "PACKAGE_SIGNATURE"));

    verify(cachedProject, times(2)).delete();
    verify(cachedRoot, times(2)).delete();
  }

  @Test
  void proxiedDownloadsKeepCachedPages() {
    underTest.invalidateCache(member("proxy"), asset("/packages/nxdemo-pkg/1.0/nxdemo_pkg-1.0.tar.gz", "PACKAGE"));

    verify(cachedProject, never()).delete();
    verify(cachedRoot, never()).delete();
  }

  @Test
  void memberPageChangesDropTheMatchingMergedPage() {
    underTest.invalidateCache(member("proxy"), asset("/simple/nxdemo-pkg/", "INDEX"));
    verify(cachedProject).delete();
    verify(cachedRoot, never()).delete();

    underTest.invalidateCache(member("proxy"), asset("/simple/", "ROOT_INDEX"));
    verify(cachedRoot).delete();
  }

  @Test
  void onlyGroupsWithProxyMembersCacheMergedPages() throws Exception {
    PyPiGroupFacet group = spy(underTest);
    doReturn(List.of()).when(group).proxyMembers();

    PyPiGroupFacet.MergeStart hostedOnly = group.startMerge();
    assertThat(hostedOnly.cache(), equalTo(false));
    group.buildIndexRoot(PROJECT, () -> "<html></html>", hostedOnly);
    verify(group, never()).saveToCache(any(), any());

    doReturn(List.of(proxy(1440))).when(group).proxyMembers();
    assertThat(group.startMerge().cache(), equalTo(true));
  }

  @Test
  void mergedPagesAreFreshUntilInvalidated() throws Exception {
    PyPiGroupFacet group = spy(underTest);
    doReturn(List.of(proxy(-1))).when(group).proxyMembers();

    Content merged = group.buildMergedIndexRoot(PROJECT, () -> "<html></html>", false, group.startMerge());
    assertThat(group.isFresh(merged), equalTo(true));

    doReturn(List.of()).when(group).members();
    group.invalidateGroupCaches();
    assertThat(group.isFresh(merged), equalTo(false));
  }

  @Test
  void aMergeThatStartedBeforeTheGroupCacheWasInvalidatedIsStale() throws Exception {
    PyPiGroupFacet group = spy(underTest);
    doReturn(List.of(proxy(-1))).when(group).proxyMembers();

    PyPiGroupFacet.MergeStart merge = group.startMerge();
    doReturn(List.of()).when(group).members();
    group.invalidateGroupCaches();
    Content merged = group.buildMergedIndexRoot(PROJECT, () -> "<html></html>", false, merge);

    assertThat(group.isFresh(merged), equalTo(false));
  }

  @Test
  void pagesMergedFromProxiesExpireWithTheShortestProxyMetadataMaxAge() throws Exception {
    PyPiGroupFacet group = spy(underTest);
    doReturn(List.of(proxy(60), proxy(10), proxy(-1))).when(group).proxyMembers();
    PyPiGroupFacet.MergeStart now = group.startMerge();

    Content recent = group.buildMergedIndexRoot(PROJECT, () -> "<html></html>", false,
        new PyPiGroupFacet.MergeStart(0, DateTime.now().minusMinutes(9), now.cacheToken(), true));
    Content old = group.buildMergedIndexRoot(PROJECT, () -> "<html></html>", false,
        new PyPiGroupFacet.MergeStart(0, DateTime.now().minusMinutes(11), now.cacheToken(), true));

    assertThat(group.isFresh(recent), equalTo(true));
    assertThat(group.isFresh(old), equalTo(false));
  }

  @Test
  void aMergeThatRacedAMemberChangeIsNotKept() throws Exception {
    PyPiGroupFacet group = spy(underTest);
    doReturn(List.of(proxy(-1))).when(group).proxyMembers();
    doReturn(mock(Content.class)).when(group).saveToCache(eq(PROJECT), any());

    group.buildMergedIndexRoot(PROJECT, () -> "<html></html>", true, group.startMerge());
    verify(cachedProject, never()).delete();

    PyPiGroupFacet.MergeStart raced = group.startMerge();
    group.invalidateCache(member("hosted"), asset("/packages/nxdemo-pkg/1.1/nxdemo_pkg-1.1.tar.gz", "PACKAGE"));
    group.buildMergedIndexRoot(PROJECT, () -> "<html></html>", true, raced);

    // once by the invalidation, once more for the page saved by the raced merge
    verify(cachedProject, times(2)).delete();
  }

  @Test
  void newHostedFilesDropCachedPages() {
    PyPiGroupFacet group = spy(underTest);
    Repository hosted = member("hosted");
    when(hosted.getName()).thenReturn("pypi-hosted");
    doReturn(List.of(hosted)).when(group).transitiveMembers();
    Asset created = asset("/packages/nxdemo-pkg/1.1/nxdemo_pkg-1.1.tar.gz", "PACKAGE");
    AssetCreatedEvent event = mock(AssetCreatedEvent.class);
    when(event.getRepository()).thenReturn(Optional.of(hosted));
    when(event.getAsset()).thenReturn(created);

    group.onAssetCreatedEvent(event);

    verify(cachedProject).delete();
    verify(cachedRoot).delete();
  }

  @Test
  void restoredFilesDropCachedPages() {
    PyPiGroupFacet group = spy(underTest);
    Repository hosted = member("hosted");
    when(hosted.getName()).thenReturn("pypi-hosted");
    doReturn(List.of(hosted)).when(group).transitiveMembers();

    AssetRestoredEvent assetRestored = mock(AssetRestoredEvent.class);
    when(assetRestored.getRepository()).thenReturn(Optional.of(hosted));
    Asset restored = asset("/packages/nxdemo-pkg/1.1/nxdemo_pkg-1.1.tar.gz", "PACKAGE");
    when(assetRestored.getAsset()).thenReturn(restored);
    group.onAssetRestoredEvent(assetRestored);
    verify(cachedProject).delete();
    verify(cachedRoot).delete();

    ComponentRestoredEvent componentRestored = mock(ComponentRestoredEvent.class);
    when(componentRestored.getRepository()).thenReturn(Optional.of(hosted));
    Component component = mock(Component.class);
    when(component.name()).thenReturn("nxdemo-pkg");
    when(componentRestored.getComponent()).thenReturn(component);
    group.onComponentRestoredEvent(componentRestored);
    verify(cachedProject, times(2)).delete();
    verify(cachedRoot, times(2)).delete();
  }

  @Test
  void membersAreResolvedWhileAMemberGroupRestarts() {
    configureMembers(underTestRepository, "pypi-all", "pypi-nested", "pypi-hosted");
    Repository nested = repository("pypi-nested", "group", "pypi-proxy", "pypi-hosted", "pypi-all");
    GroupFacet restarting = mock(GroupFacet.class);
    when(restarting.members()).thenThrow(new InvalidStateException("STOPPED", new String[]{"STARTED"}));
    when(restarting.allMembers()).thenThrow(new InvalidStateException("STOPPED", new String[]{"STARTED"}));
    when(restarting.leafMembers()).thenThrow(new InvalidStateException("STOPPED", new String[]{"STARTED"}));
    when(nested.facet(GroupFacet.class)).thenReturn(restarting);
    Repository proxy = repository("pypi-proxy", "proxy");
    Repository hosted = repository("pypi-hosted", "hosted");

    assertThat(underTest.transitiveMembers(), equalTo(List.of(nested, hosted, proxy)));
    assertThat(underTest.proxyMembers(), equalTo(List.of(proxy)));
  }

  @Test
  void invalidatingANestedMemberInvalidatesItsParents() throws Exception {
    configureMembers(underTestRepository, "pypi-all", "pypi-nested");
    repository("pypi-nested", "group", "pypi-proxy");
    repository("pypi-proxy", "proxy");
    when(repositoryManager.get("pypi-proxy").getConfiguration().attributes("proxy")).thenReturn(
        new NestedAttributesMap("proxy", new HashMap<>(Map.of("metadataMaxAge", -1))));
    Content merged = underTest.buildMergedIndexRoot(PROJECT, () -> "<html></html>", false, underTest.startMerge());

    underTest.onRepositoryCacheInvalidationEvent(new RepositoryCacheInvalidationEvent("elsewhere"));
    underTest.onRepositoryCacheInvalidationEvent(new RepositoryCacheInvalidationEvent("pypi-all"));
    assertThat(underTest.isFresh(merged), equalTo(true));
    verify(eventManager, never()).post(any());

    underTest.onRepositoryCacheInvalidationEvent(new RepositoryCacheInvalidationEvent("pypi-nested"));
    assertThat(underTest.isFresh(merged), equalTo(false));
    // and passes it on to its own parents
    verify(eventManager).post(isA(RepositoryCacheInvalidationEvent.class));

    Content mergedAgain = underTest.buildMergedIndexRoot(PROJECT, () -> "<html></html>", false, underTest.startMerge());
    underTest.onRepositoryCacheInvalidationEvent(new RepositoryCacheInvalidationEvent("pypi-proxy"));
    assertThat(underTest.isFresh(mergedAgain), equalTo(false));
  }

  @Test
  void purgesWithoutAssetDetailsInvalidateTheWholeGroup() throws Exception {
    PyPiGroupFacet group = spy(underTest);
    Repository hosted = member("hosted");
    when(hosted.getName()).thenReturn("pypi-hosted");
    doReturn(List.of(hosted)).when(group).transitiveMembers();
    doReturn(List.of(proxy(-1))).when(group).proxyMembers();

    Content beforeComponentPurge =
        group.buildMergedIndexRoot(PROJECT, () -> "<html></html>", false, group.startMerge());
    ComponentPurgedEvent componentPurged = mock(ComponentPurgedEvent.class);
    when(componentPurged.getRepository()).thenReturn(Optional.of(hosted));
    when(componentPurged.getAssets()).thenReturn(null);
    group.onComponentPurgedEvent(componentPurged);
    assertThat(group.isFresh(beforeComponentPurge), equalTo(false));

    Content beforeAssetPurge = group.buildMergedIndexRoot(PROJECT, () -> "<html></html>", false, group.startMerge());
    AssetPurgedEvent assetPurged = mock(AssetPurgedEvent.class);
    when(assetPurged.getRepository()).thenReturn(Optional.of(hosted));
    when(assetPurged.getAssets()).thenReturn(null);
    group.onAssetPurgedEvent(assetPurged);
    assertThat(group.isFresh(beforeAssetPurge), equalTo(false));
  }

  @Test
  void savingItsOwnPagesDoesNotInvalidateTheGroup() {
    configureMembers(underTestRepository, "pypi-group", "pypi-hosted");
    repository("pypi-hosted", "hosted");
    AssetCreatedEvent event = mock(AssetCreatedEvent.class);
    when(event.getRepository()).thenReturn(Optional.of(underTestRepository));
    Asset saved = asset(PROJECT, "INDEX");
    when(event.getAsset()).thenReturn(saved);

    underTest.onAssetCreatedEvent(event);

    verify(cachedProject, never()).delete();
  }

  @Test
  void cleanupPurgesDropCachedPages() {
    PyPiGroupFacet group = spy(underTest);
    Repository hosted = member("hosted");
    when(hosted.getName()).thenReturn("pypi-hosted");
    doReturn(List.of(hosted)).when(group).transitiveMembers();
    FluentAsset purged = mock(FluentAsset.class);
    when(purged.path()).thenReturn("/packages/nxdemo-pkg/1.0/nxdemo_pkg-1.0.tar.gz");
    when(purged.kind()).thenReturn("PACKAGE");

    ComponentPurgedEvent componentPurged = mock(ComponentPurgedEvent.class);
    when(componentPurged.getRepository()).thenReturn(Optional.of(hosted));
    when(componentPurged.getAssets()).thenReturn(List.of(purged));
    group.onComponentPurgedEvent(componentPurged);
    verify(cachedProject).delete();
    verify(cachedRoot).delete();

    AssetPurgedEvent assetPurged = mock(AssetPurgedEvent.class);
    when(assetPurged.getRepository()).thenReturn(Optional.of(hosted));
    when(assetPurged.getAssets()).thenReturn(List.of(purged));
    group.onAssetPurgedEvent(assetPurged);
    verify(cachedProject, times(2)).delete();

    Repository stranger = member("hosted");
    when(stranger.getName()).thenReturn("elsewhere");
    when(componentPurged.getRepository()).thenReturn(Optional.of(stranger));
    group.onComponentPurgedEvent(componentPurged);
    verify(cachedProject, times(2)).delete();
  }

  private static Repository member(final String type) {
    Repository repository = mock(Repository.class);
    Type repositoryType = mock(Type.class);
    when(repositoryType.getValue()).thenReturn(type);
    when(repository.getType()).thenReturn(repositoryType);
    return repository;
  }

  private Repository repository(final String name, final String type, final String... memberNames) {
    Repository repository = member(type);
    configureMembers(repository, name, memberNames);
    when(repositoryManager.get(name)).thenReturn(repository);
    return repository;
  }

  private static void configureMembers(final Repository repository, final String name, final String... memberNames) {
    when(repository.getName()).thenReturn(name);
    Configuration configuration = mock(Configuration.class);
    when(configuration.attributes("group")).thenReturn(
        new NestedAttributesMap("group", new HashMap<>(Map.of("memberNames", List.of(memberNames)))));
    when(repository.getConfiguration()).thenReturn(configuration);
  }

  private static Repository proxy(final int metadataMaxAgeMinutes) {
    Repository repository = member("proxy");
    Configuration configuration = mock(Configuration.class);
    when(configuration.attributes("proxy")).thenReturn(
        new NestedAttributesMap("proxy", new HashMap<>(Map.of("metadataMaxAge", metadataMaxAgeMinutes))));
    when(repository.getConfiguration()).thenReturn(configuration);
    return repository;
  }

  private static Asset asset(final String path, final String kind) {
    Asset asset = mock(Asset.class);
    when(asset.path()).thenReturn(path);
    when(asset.kind()).thenReturn(kind);
    return asset;
  }
}
