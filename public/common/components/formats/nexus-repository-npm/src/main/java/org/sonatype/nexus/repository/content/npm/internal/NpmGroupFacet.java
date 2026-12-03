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

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import javax.annotation.Nullable;

import org.sonatype.nexus.common.collect.NestedAttributesMap;
import org.sonatype.nexus.common.cooperation2.Cooperation2;
import org.sonatype.nexus.common.cooperation2.Cooperation2Factory;
import org.sonatype.nexus.common.event.EventAware;
import org.sonatype.nexus.distributed.event.service.api.common.RepositoryCacheInvalidationEvent;
import org.sonatype.nexus.repository.Facet.Exposed;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.Type;
import org.sonatype.nexus.repository.cache.CacheInfo;
import org.sonatype.nexus.repository.cache.RepositoryCacheInvalidationService;
import org.sonatype.nexus.repository.config.Configuration;
import org.sonatype.nexus.repository.content.Asset;
import org.sonatype.nexus.repository.content.event.asset.AssetCreatedEvent;
import org.sonatype.nexus.repository.content.event.asset.AssetDeletedEvent;
import org.sonatype.nexus.repository.content.event.asset.AssetEvent;
import org.sonatype.nexus.repository.content.event.asset.AssetPurgedEvent;
import org.sonatype.nexus.repository.content.event.asset.AssetRestoredEvent;
import org.sonatype.nexus.repository.content.event.asset.AssetUploadedEvent;
import org.sonatype.nexus.repository.content.event.component.ComponentDeletedEvent;
import org.sonatype.nexus.repository.content.event.component.ComponentEvent;
import org.sonatype.nexus.repository.content.event.component.ComponentPurgedEvent;
import org.sonatype.nexus.repository.content.event.component.ComponentRestoredEvent;
import org.sonatype.nexus.repository.content.fluent.FluentAsset;
import org.sonatype.nexus.repository.content.npm.NpmContentFacet;
import org.sonatype.nexus.repository.group.GroupFacetImpl;
import org.sonatype.nexus.repository.manager.RepositoryManager;
import org.sonatype.nexus.repository.npm.internal.NpmAttributes.AssetKind;
import org.sonatype.nexus.repository.npm.internal.NpmFieldMatcher;
import org.sonatype.nexus.repository.npm.internal.NpmJsonUtils;
import org.sonatype.nexus.repository.npm.internal.NpmMetadataUtils;
import org.sonatype.nexus.repository.npm.internal.NpmPackageId;
import org.sonatype.nexus.repository.types.GroupType;
import org.sonatype.nexus.repository.types.ProxyType;
import org.sonatype.nexus.repository.view.Content;
import org.sonatype.nexus.repository.view.ContentTypes;
import org.sonatype.nexus.repository.view.payloads.BytesPayload;
import org.sonatype.nexus.validation.ConstraintViolationFactory;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.eventbus.AllowConcurrentEvents;
import com.google.common.eventbus.Subscribe;
import com.google.common.reflect.TypeToken;
import org.joda.time.DateTime;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import static java.util.Objects.nonNull;
import static org.sonatype.nexus.repository.content.npm.NpmContentFacet.metadataPath;
import static org.sonatype.nexus.repository.npm.internal.NpmFieldFactory.REMOVE_DEFAULT_FIELDS_MATCHERS;
import static org.sonatype.nexus.repository.npm.internal.NpmFieldFactory.rewriteTarballUrlMatcher;

/**
 * npm group facet: merges the package roots (packuments) of the members, first member winning for each version, and
 * caches the merged documents of groups that have proxy members.
 *
 * @since 3.next
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
@Exposed
public class NpmGroupFacet
    extends GroupFacetImpl
    implements EventAware.Asynchronous
{
  @Nullable
  private Cooperation2Factory.Builder cooperationBuilder;

  @Nullable
  private Cooperation2 packageRootCooperation;

  private final AtomicLong invalidations = new AtomicLong();

  @Autowired
  public NpmGroupFacet(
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
      @Value("${nexus.npm.packageRoot.cooperation.enabled:true}") final boolean cooperationEnabled,
      @Value("${nexus.npm.packageRoot.cooperation.majorTimeout:0s}") final Duration majorTimeout,
      @Value("${nexus.npm.packageRoot.cooperation.minorTimeout:30s}") final Duration minorTimeout,
      @Value("${nexus.npm.packageRoot.cooperation.threadsPerKey:100}") final int threadsPerKey)
  {
    this.cooperationBuilder = cooperationFactory.configure()
        .enabled(cooperationEnabled)
        .majorTimeout(majorTimeout)
        .minorTimeout(minorTimeout)
        .threadsPerKey(threadsPerKey);
  }

  @Override
  protected void doInit(final Configuration configuration) throws Exception {
    super.doInit(configuration);
    if (nonNull(cooperationBuilder)) {
      packageRootCooperation = cooperationBuilder.build(getRepository().getName() + ":packageRoot");
    }
  }

  /**
   * Marks the start of a merge, before the members are read. Pass it to {@link #buildPackageRoot}, which caches the
   * result only if {@link MergeStart#cache()} and no member changed meanwhile.
   *
   * Only groups with proxy members cache merged package roots: a proxied package root (registry.npmjs.org serves
   * megabytes for popular packages) is expensive to merge, while hosted package roots are cheap to merge on every
   * request, so groups of hosted repositories never depend on change events to stay current.
   */
  public MergeStart startMerge() {
    // a metadata max age of 0 makes every cached package root stale at once, caching would only rewrite blobs
    boolean cache = !proxyMembers().isEmpty() && !Duration.ZERO.equals(proxyMetadataMaxAge());
    return new MergeStart(invalidations.get(), DateTime.now(), cacheController.current().getCacheToken(), cache);
  }

  /**
   * Returns whether a cached package root can be served without asking the members. Member changes drop cached
   * package roots through events; they also expire with the shortest proxy metadata max age, since proxies only
   * refresh when asked, which also bounds how long a lost event can keep a package root stale.
   */
  public boolean isFresh(final Content content) {
    CacheInfo cacheInfo = content.getAttributes().get(CacheInfo.class);
    if (cacheInfo == null || isStale(content)) {
      return false;
    }
    Duration maxAge = proxyMetadataMaxAge();
    return maxAge == null || cacheInfo.getLastVerified().plus(maxAge.toMillis()).isAfterNow();
  }

  /**
   * Returns the cached merged package root, if any, ready to be served.
   */
  @Nullable
  public Content getFromCache(final NpmPackageId packageId) {
    return content().assets().path(metadataPath(packageId)).find()
        .map(FluentAsset::download)
        .map(content -> serve(packageId, content))
        .orElse(null);
  }

  /**
   * Merges the package roots the members returned, in member order, and caches the result when {@code merge} allows.
   * Concurrent requests for the same package share one merge.
   */
  public Content buildPackageRoot(
      final NpmPackageId packageId,
      final List<Content> memberPackageRoots,
      final MergeStart merge) throws IOException
  {
    if (!merge.cache() || packageRootCooperation == null) {
      return mergeAndMaybeCache(packageId, memberPackageRoots, merge);
    }
    return packageRootCooperation
        .on(() -> mergeAndMaybeCache(packageId, memberPackageRoots, merge))
        .cooperate(packageId.id());
  }

  private Content mergeAndMaybeCache(
      final NpmPackageId packageId,
      final List<Content> memberPackageRoots,
      final MergeStart merge) throws IOException
  {
    NestedAttributesMap merged = merge(memberPackageRoots);
    Content content = new Content(new BytesPayload(NpmJsonUtils.bytes(merged), ContentTypes.APPLICATION_JSON));
    // valid from when the members were read, not from when the merge was saved
    content.getAttributes().set(CacheInfo.class, new CacheInfo(merge.startedAt(), merge.cacheToken()));
    if (!merge.cache()) {
      return serve(packageId, content);
    }

    Content saved = content().put(packageId, content).download();
    if (merge.invalidations() != invalidations.get()) {
      // a member changed while merging, the saved package root may not include the change
      deleteCached(metadataPath(packageId));
      return serve(packageId, content);
    }
    return serve(packageId, saved);
  }

  @VisibleForTesting
  static NestedAttributesMap merge(final List<Content> memberPackageRoots) throws IOException {
    if (memberPackageRoots.size() == 1) {
      return NpmMetadataUtils.parseContent(memberPackageRoots.get(0));
    }
    // the last document dominates a merge, and the first member should win
    List<Content> recessiveFirst = new ArrayList<>(memberPackageRoots);
    Collections.reverse(recessiveFirst);
    return NpmMetadataUtils.mergeContents(recessiveFirst);
  }

  /**
   * Wraps a merged package root so its tarball URLs point at this group when streamed out.
   */
  private Content serve(final NpmPackageId packageId, final Content content) {
    List<NpmFieldMatcher> fieldMatchers = new ArrayList<>(REMOVE_DEFAULT_FIELDS_MATCHERS);
    fieldMatchers.add(rewriteTarballUrlMatcher(getRepository(), packageId.id()));
    return NpmFacetSupport.toNpmContent(content).fieldMatchers(fieldMatchers).packageId(packageId.id());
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

  @Subscribe
  @AllowConcurrentEvents
  public void onAssetCreatedEvent(final AssetCreatedEvent event) {
    handleAssetWrite(event);
  }

  /**
   * Hosted and proxy repositories replace a package root's blob when a version is published, deprecated, tagged or
   * unpublished, and when a proxy refreshes it.
   */
  @Subscribe
  @AllowConcurrentEvents
  public void onAssetUploadedEvent(final AssetUploadedEvent event) {
    handleAssetWrite(event);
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
    event.getRepository().filter(this::includes).ifPresent(repository -> handlePurge(event.getAssets()));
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
    event.getRepository().filter(this::includes).ifPresent(repository -> handlePurge(event.getAssets()));
  }

  /**
   * A nested group whose members changed, or a member whose caches were invalidated by hand, may change every package.
   */
  @Subscribe
  @AllowConcurrentEvents
  public void onRepositoryCacheInvalidationEvent(final RepositoryCacheInvalidationEvent event) {
    if (includes(event.getRepositoryName())) {
      invalidations.incrementAndGet();
      invalidateOwnCache();
    }
  }

  private void handlePurge(@Nullable final List<? extends Asset> assets) {
    if (assets == null) {
      // purged by id only, the affected packages are unknown
      invalidations.incrementAndGet();
      invalidateOwnCache();
    }
    else {
      assets.forEach(asset -> invalidate(packagePath(asset.path())));
    }
  }

  private void handleComponentEvent(final ComponentEvent event) {
    event.getRepository().filter(this::includes).ifPresent(repository -> {
      org.sonatype.nexus.repository.content.Component component = event.getComponent();
      invalidate(metadataPath(new NpmPackageId(emptyToNull(component.namespace()), component.name())));
    });
  }

  /**
   * Only package root writes change what a group merges: a publish writes the tarball and the package root, a proxy
   * caches tarballs it has already listed, and a nested group caches merges of members this group sees as well.
   */
  private void handleAssetWrite(final AssetEvent event) {
    boolean packageRoot = AssetKind.PACKAGE_ROOT.name().equals(event.getAsset().kind());
    boolean fromGroup = event.getRepository()
        .map(repository -> GroupType.NAME.equals(repository.getType().getValue()))
        .orElse(false);
    if (packageRoot && !fromGroup) {
      handleAssetEvent(event);
    }
  }

  private void handleAssetEvent(final AssetEvent event) {
    event.getRepository().filter(this::includes).ifPresent(repository -> invalidate(packagePath(event.getAsset().path())));
  }

  private boolean includes(final Repository repository) {
    return includes(repository.getName());
  }

  private boolean includes(final String repositoryName) {
    return transitiveMembers().stream().anyMatch(member -> member.getName().equals(repositoryName));
  }

  /**
   * Returns the package root path an asset belongs to: package roots are {@code /name} or {@code /@scope/name},
   * tarballs live below them at {@code /name/-/name-1.0.0.tgz}.
   */
  @VisibleForTesting
  static String packagePath(final String assetPath) {
    int tarball = assetPath.indexOf("/-/");
    return tarball < 0 ? assetPath : assetPath.substring(0, tarball);
  }

  private void invalidate(final String path) {
    invalidations.incrementAndGet();
    deleteCached(path);
  }

  private void deleteCached(final String path) {
    content().assets().path(path).find().ifPresent(cached -> {
      log.debug("Invalidating cached package root {} of {}", path, getRepository().getName());
      cached.delete();
    });
  }

  private NpmContentFacet content() {
    return getRepository().facet(NpmContentFacet.class);
  }

  @Nullable
  private static String emptyToNull(@Nullable final String value) {
    return value == null || value.isEmpty() ? null : value;
  }

  /**
   * The invalidation count, time and cache token at which a merge read its members, and whether to cache its result.
   */
  public record MergeStart(long invalidations, DateTime startedAt, String cacheToken, boolean cache)
  {
    /**
     * Returns this merge start with caching turned off, for a merge that misses some member's package root.
     */
    public MergeStart uncached() {
      return new MergeStart(invalidations, startedAt, cacheToken, false);
    }
  }
}
