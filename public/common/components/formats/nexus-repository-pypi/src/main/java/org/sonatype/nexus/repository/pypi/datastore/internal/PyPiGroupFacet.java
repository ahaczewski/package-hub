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

import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import javax.annotation.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

import org.sonatype.nexus.common.event.EventAware;
import org.sonatype.nexus.common.cooperation2.Cooperation2;
import org.sonatype.nexus.common.cooperation2.Cooperation2Factory;
import org.sonatype.nexus.repository.Facet.Exposed;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.Type;
import org.sonatype.nexus.distributed.event.service.api.common.RepositoryCacheInvalidationEvent;
import org.sonatype.nexus.repository.cache.RepositoryCacheInvalidationService;
import org.sonatype.nexus.repository.config.Configuration;
import org.sonatype.nexus.repository.content.Asset;
import org.sonatype.nexus.repository.content.event.asset.AssetCreatedEvent;
import org.sonatype.nexus.repository.content.event.asset.AssetDeletedEvent;
import org.sonatype.nexus.repository.content.event.asset.AssetEvent;
import org.sonatype.nexus.repository.content.event.asset.AssetPurgedEvent;
import org.sonatype.nexus.repository.content.event.asset.AssetRestoredEvent;
import org.sonatype.nexus.repository.content.event.asset.AssetUploadedEvent;
import org.sonatype.nexus.repository.cache.CacheInfo;
import org.sonatype.nexus.repository.content.event.component.ComponentDeletedEvent;
import org.sonatype.nexus.repository.content.event.component.ComponentEvent;
import org.sonatype.nexus.repository.content.event.component.ComponentPurgedEvent;
import org.sonatype.nexus.repository.content.event.component.ComponentRestoredEvent;
import org.sonatype.nexus.repository.content.fluent.FluentAsset;
import org.sonatype.nexus.repository.group.GroupFacetImpl;
import org.sonatype.nexus.repository.manager.RepositoryManager;
import org.sonatype.nexus.repository.pypi.datastore.PypiContentFacet;
import org.sonatype.nexus.repository.pypi.AssetKind;
import org.sonatype.nexus.repository.pypi.internal.PyPiFileUtils;
import org.sonatype.nexus.repository.types.GroupType;
import org.sonatype.nexus.repository.types.HostedType;
import org.sonatype.nexus.repository.types.ProxyType;
import org.sonatype.nexus.repository.view.Content;
import org.sonatype.nexus.repository.view.ContentTypes;
import org.sonatype.nexus.repository.view.payloads.StringPayload;
import org.sonatype.nexus.repository.view.payloads.TempBlob;
import org.sonatype.nexus.validation.ConstraintViolationFactory;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.eventbus.AllowConcurrentEvents;
import com.google.common.eventbus.Subscribe;
import com.google.common.reflect.TypeToken;
import org.joda.time.DateTime;

import static com.google.common.base.Preconditions.checkArgument;
import static java.util.Objects.isNull;
import static java.util.Objects.nonNull;
import static org.sonatype.nexus.repository.pypi.AssetKind.INDEX;
import static org.sonatype.nexus.repository.pypi.AssetKind.ROOT_INDEX;
import static org.sonatype.nexus.repository.pypi.datastore.internal.ContentPypiPathUtils.indexPath;
import static org.sonatype.nexus.repository.pypi.internal.PyPiStorageUtils.HASH_ALGORITHMS;

/**
 * PyPI specific implementation of {@link GroupFacetImpl} allowing for {@link Cooperation2}, merging and caching
 *
 * @since 3.29
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
@Exposed
public class PyPiGroupFacet
    extends GroupFacetImpl
    implements EventAware.Asynchronous
{
  @Nullable
  private Cooperation2Factory.Builder cooperationBuilder;

  @Nullable
  private Cooperation2 indexRootCooperation;

  private final AtomicLong invalidations = new AtomicLong();

  private PypiContentFacet contentFacet;

  @Autowired
  public PyPiGroupFacet(
      final RepositoryManager repositoryManager,
      final ConstraintViolationFactory constraintViolationFactory,
      @Qualifier(GroupType.NAME) final Type groupType,
      final RepositoryCacheInvalidationService repositoryCacheInvalidationService)
  {
    super(repositoryManager, constraintViolationFactory, groupType, repositoryCacheInvalidationService);
  }

  @Autowired
  protected void configureCooperation(
      final Cooperation2Factory cooperationFactory,
      @Value("${nexus.pypi.indexRoot.cooperation.enabled:true}") final boolean cooperationEnabled,
      @Value("${nexus.pypi.indexRoot.cooperation.majorTimeout:0s}") final Duration majorTimeout,
      @Value("${nexus.pypi.indexRoot.cooperation.minorTimeout:30s}") final Duration minorTimeout,
      @Value("${nexus.pypi.indexRoot.cooperation.threadsPerKey:100}") final int threadsPerKey)
  {
    this.cooperationBuilder = cooperationFactory.configure()
        .enabled(cooperationEnabled)
        .majorTimeout(majorTimeout)
        .minorTimeout(minorTimeout)
        .threadsPerKey(threadsPerKey);
  }

  @VisibleForTesting
  void buildCooperation() {
    if (nonNull(cooperationBuilder)) {
      this.indexRootCooperation = cooperationBuilder.build(getRepository().getName() + ":indexRoot");
    }
  }

  @Override
  protected void doInit(final Configuration configuration) throws Exception {
    super.doInit(configuration);
    contentFacet = facet(PypiContentFacet.class);
    buildCooperation();
  }

  /**
   * Marks the start of a merge, before the members are read. Pass it to {@link #buildIndexRoot}, which caches the
   * result only if {@link MergeStart#cache()} and no member changed meanwhile.
   *
   * Only groups with proxy members cache merged pages: merging a proxied index (pypi.org's root lists every project)
   * is expensive, while hosted pages are rendered from the database and cheap to merge on every request, so groups of
   * hosted repositories never depend on change events to stay current.
   */
  public MergeStart startMerge() {
    return new MergeStart(invalidations.get(), DateTime.now(), cacheController.current().getCacheToken(),
        !proxyMembers().isEmpty());
  }

  /**
   * Returns whether a cached merged page can be served without asking the members. Member changes drop cached pages
   * through events; the pages also expire with the shortest proxy metadata max age, since proxies only refresh when
   * asked, which also bounds how long a lost event can keep a page stale.
   */
  public boolean isFresh(final Content content) {
    CacheInfo cacheInfo = content.getAttributes().get(CacheInfo.class);
    if (cacheInfo == null || isStale(content)) {
      return false;
    }
    Duration maxAge = proxyMetadataMaxAge();
    return maxAge == null || cacheInfo.getLastVerified().plus(maxAge.toMillis()).isAfterNow();
  }

  @VisibleForTesting
  List<Repository> proxyMembers() {
    return transitiveMembers().stream()
        .filter(member -> ProxyType.NAME.equals(member.getType().getValue()))
        .toList();
  }

  /**
   * Returns the members at any depth, without this group. Membership is read from the repository configurations
   * rather than the member group facets, which refuse to answer while a member group restarts after its own
   * membership changed, exactly when this group needs to know.
   */
  @VisibleForTesting
  List<Repository> transitiveMembers() {
    List<Repository> members = new ArrayList<>();
    Set<String> seen = new HashSet<>(Set.of(getRepository().getName()));
    Deque<Repository> groups = new ArrayDeque<>(List.of(getRepository()));
    while (!groups.isEmpty()) {
      for (String name : memberNames(groups.pop())) {
        Repository member = repositoryManager.get(name);
        if (member != null && seen.add(member.getName())) {
          members.add(member);
          if (GroupType.NAME.equals(member.getType().getValue())) {
            groups.push(member);
          }
        }
      }
    }
    return members;
  }

  private static Collection<String> memberNames(final Repository group) {
    Collection<String> names = group.getConfiguration().attributes(CONFIG_KEY).get("memberNames",
        new TypeToken<Collection<String>>()
        {
        });
    return names == null ? List.of() : names;
  }

  @Nullable
  private Duration proxyMetadataMaxAge() {
    return proxyMembers().stream()
        .map(member -> member.getConfiguration().attributes("proxy").get("metadataMaxAge", Number.class))
        .filter(minutes -> minutes != null && minutes.longValue() >= 0)
        .map(minutes -> Duration.ofMinutes(minutes.longValue()))
        .min(Comparator.naturalOrder())
        .orElse(null);
  }

  /**
   * Merges the member pages and caches the result. Concurrent requests for the same path share one merge.
   */
  public Content buildIndexRoot(final String name, final Supplier<String> lazyMergeResult, final MergeStart merge)
      throws IOException
  {
    if (!merge.cache()) {
      return buildMergedIndexRoot(name, lazyMergeResult, false, merge);
    }
    if (isNull(indexRootCooperation)) {
      return buildMergedIndexRoot(name, lazyMergeResult, true, merge);
    }

    try {
      return indexRootCooperation
          .on(() -> buildMergedIndexRoot(name, lazyMergeResult, true, merge))
          .cooperate(name);
    }
    catch (IOException e) {
      log.error("Unable to use Cooperation to merge {} for repository {}",
          name, getRepository().getName(), e);
    }

    return buildMergedIndexRoot(name, lazyMergeResult, false, merge); // last resort, merge but don't cache
  }

  protected Content buildMergedIndexRoot(
      final String name,
      final Supplier<String> lazyMergeResult,
      final boolean save,
      final MergeStart merge) throws IOException
  {
    try {
      String html = lazyMergeResult.get();
      Content newContent = new Content(new StringPayload(html, ContentTypes.TEXT_HTML));
      // valid from when the members were read, not from when the page was saved
      newContent.getAttributes().set(CacheInfo.class, new CacheInfo(merge.startedAt(), merge.cacheToken()));
      if (!save) {
        return newContent;
      }
      Content saved = saveToCache(name, newContent);
      if (merge.invalidations() != invalidations.get()) {
        // a member changed while merging, the saved page may not include the change
        deleteCached(name);
      }
      return saved;
    }
    catch (UncheckedIOException e) { // NOSONAR: unchecked wrapper, we're only interested in its cause
      throw e.getCause();
    }
  }

  @Subscribe
  @AllowConcurrentEvents
  public void onAssetCreatedEvent(final AssetCreatedEvent event) {
    handleAssetEvent(event);
  }

  @Subscribe
  @AllowConcurrentEvents
  public void onAssetUploadedEvent(final AssetUploadedEvent event) {
    handleAssetEvent(event);
  }

  @Subscribe
  @AllowConcurrentEvents
  public void onAssetDeletedEvent(final AssetDeletedEvent event) {
    handleAssetEvent(event);
  }

  @Subscribe
  @AllowConcurrentEvents
  public void onAssetRestoredEvent(final AssetRestoredEvent event) {
    handleAssetEvent(event);
  }

  @Subscribe
  @AllowConcurrentEvents
  public void onAssetPurgedEvent(final AssetPurgedEvent event) {
    event.getRepository().filter(this::includes).ifPresent(repository -> handlePurge(repository, event.getAssets()));
  }

  @Subscribe
  @AllowConcurrentEvents
  public void onComponentDeletedEvent(final ComponentDeletedEvent event) {
    handleComponentEvent(event);
  }

  @Subscribe
  @AllowConcurrentEvents
  public void onComponentRestoredEvent(final ComponentRestoredEvent event) {
    handleComponentEvent(event);
  }

  @Subscribe
  @AllowConcurrentEvents
  public void onComponentPurgedEvent(final ComponentPurgedEvent event) {
    event.getRepository().filter(this::includes).ifPresent(repository -> handlePurge(repository, event.getAssets()));
  }

  /**
   * A nested group whose members changed, or a member whose caches were invalidated by hand, may change every page.
   */
  @Subscribe
  @AllowConcurrentEvents
  public void onRepositoryCacheInvalidationEvent(final RepositoryCacheInvalidationEvent event) {
    if (includes(event.getRepositoryName())) {
      invalidateOwnCache();
    }
  }

  private void handlePurge(final Repository repository, @Nullable final List<? extends Asset> assets) {
    if (assets == null) {
      // purged by id only, the affected projects are unknown
      invalidateOwnCache();
    }
    else {
      assets.forEach(asset -> invalidateCache(repository, asset));
    }
  }

  private void handleComponentEvent(final ComponentEvent event) {
    event.getRepository().filter(this::includes).ifPresent(repository -> {
      invalidate(indexPath(event.getComponent().name()));
      invalidate(indexPath());
    });
  }

  private void handleAssetEvent(final AssetEvent event) {
    event.getRepository().filter(this::includes).ifPresent(repository -> invalidateCache(repository, event.getAsset()));
  }

  private boolean includes(final Repository repository) {
    return includes(repository.getName());
  }

  private boolean includes(final String repositoryName) {
    return transitiveMembers().stream().anyMatch(member -> member.getName().equals(repositoryName));
  }

  /**
   * Drops the merged pages a member change can affect.
   */
  @VisibleForTesting
  void invalidateCache(final Repository member, final Asset asset) {
    String kind = asset.kind();
    if (ROOT_INDEX.name().equals(kind)) {
      invalidate(indexPath());
    }
    else if (INDEX.name().equals(kind)) {
      invalidate(asset.path());
    }
    else if (HostedType.NAME.equals(member.getType().getValue())) {
      invalidate(indexPath(PyPiFileUtils.extractNameFromPath(asset.path())));
      invalidate(indexPath());
    }
  }

  private void invalidate(final String path) {
    invalidations.incrementAndGet();
    deleteCached(path);
  }

  private void deleteCached(final String path) {
    getRepository().facet(PypiContentFacet.class).getAsset(path).ifPresent(cached -> {
      log.debug("Invalidating cached content {} of {}", path, getRepository().getName());
      cached.delete();
    });
  }

  @Nullable
  public Content getFromCache(final String name, final AssetKind assetKind) {
    checkArgument(INDEX.equals(assetKind) || ROOT_INDEX.equals(assetKind), "Only index files are cached");
    return getRepository().facet(PypiContentFacet.class).getAsset(name)
        .map(FluentAsset::download)
        .orElse(null);
  }

  public Content saveToCache(final String name, final Content content) {
    try (TempBlob tempBlob = contentFacet.blobs().ingest(content, HASH_ALGORITHMS)) {
      return contentFacet.assets()
          .path(name)
          .kind(INDEX.name())
          .blob(tempBlob)
          .save()
          .markAsCached(content)
          .download();
    }
  }

  /**
   * The invalidation count, time and cache token at which a merge read its members, and whether to cache its result.
   */
  public record MergeStart(long invalidations, DateTime startedAt, String cacheToken, boolean cache)
  {
  }
}
