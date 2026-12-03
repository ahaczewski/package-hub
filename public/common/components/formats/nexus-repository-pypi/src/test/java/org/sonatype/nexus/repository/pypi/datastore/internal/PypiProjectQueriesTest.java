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

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import org.sonatype.nexus.common.collect.NestedAttributesMap;
import org.sonatype.nexus.common.entity.EntityUUID;
import org.sonatype.nexus.datastore.api.DataSession;
import org.sonatype.nexus.datastore.mybatis.handlers.ExternalMetadataTypeHandler;
import org.sonatype.nexus.repository.content.Asset;
import org.sonatype.nexus.repository.content.store.AssetData;
import org.sonatype.nexus.repository.content.store.BlobRefTypeHandler;
import org.sonatype.nexus.repository.content.store.ComponentData;
import org.sonatype.nexus.repository.content.store.ContentRepositoryData;
import org.sonatype.nexus.repository.pypi.AssetKind;
import org.sonatype.nexus.repository.pypi.datastore.internal.store.PypiAssetBlobDAO;
import org.sonatype.nexus.repository.pypi.datastore.internal.store.PypiAssetDAO;
import org.sonatype.nexus.repository.pypi.datastore.internal.store.PypiComponentDAO;
import org.sonatype.nexus.repository.pypi.datastore.internal.store.PypiContentRepositoryDAO;
import org.sonatype.nexus.testdb.DataSessionConfiguration;
import org.sonatype.nexus.testdb.DatabaseExtension;
import org.sonatype.nexus.testdb.DatabaseTest;
import org.sonatype.nexus.testdb.TestDataSessionSupplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.assertj.core.api.Assertions.assertThat;
import static org.sonatype.nexus.datastore.api.DataStoreManager.DEFAULT_DATASTORE_NAME;
import static org.sonatype.nexus.repository.content.store.InternalIds.internalAssetId;
import static org.sonatype.nexus.repository.content.store.InternalIds.internalComponentId;
import static org.sonatype.nexus.repository.pypi.datastore.internal.PypiContentFacetImpl.DISTRIBUTIONS_FILTER;
import static org.sonatype.nexus.repository.pypi.datastore.internal.PypiContentFacetImpl.distributionsParams;

/**
 * Runs the queries behind {@link PypiContentFacetImpl#distributions(String)} and
 * {@link PypiContentFacetImpl#projectNames()} against real databases, the way the content stores issue them, with the
 * trash columns in use.
 */
@ExtendWith(DatabaseExtension.class)
class PypiProjectQueriesTest
{
  @DataSessionConfiguration(daos = {PypiContentRepositoryDAO.class, PypiComponentDAO.class, PypiAssetBlobDAO.class,
      PypiAssetDAO.class}, typeHandlers = {BlobRefTypeHandler.class, ExternalMetadataTypeHandler.class},
      postgresql = true)
  TestDataSessionSupplier sessionRule;

  private int repositoryId;

  private int otherRepositoryId;

  @BeforeEach
  void setUp() {
    repositoryId = createRepository();
    otherRepositoryId = createRepository();

    ComponentData fooBar1 = createComponent(repositoryId, "foo-bar", "1.0");
    createAsset(repositoryId, fooBar1, "/packages/foo-bar/1.0/foo_bar-1.0-py3-none-any.whl", AssetKind.PACKAGE);
    createAsset(repositoryId, fooBar1, "/packages/foo-bar/1.0/foo_bar-1.0.tar.gz", AssetKind.PACKAGE);
    createAsset(repositoryId, fooBar1, "/packages/foo-bar/1.0/foo_bar-1.0.tar.gz.asc", AssetKind.PACKAGE_SIGNATURE);
    createAsset(repositoryId, fooBar1, "/packages/foo-bar/1.0/foo_bar-1.0-py3-none-any.whl.metadata",
        AssetKind.PACKAGE_METADATA);
    ComponentData fooBar2 = createComponent(repositoryId, "foo-bar", "2.0");
    createAsset(repositoryId, fooBar2, "/packages/foo-bar/2.0/foo_bar-2.0-py3-none-any.whl", AssetKind.PACKAGE);
    Asset trashed =
        createAsset(repositoryId, fooBar2, "/packages/foo-bar/2.0/foo_bar-2.0.tar.gz", AssetKind.PACKAGE);
    commit(session -> session.access(PypiAssetDAO.class).trashAsset(internalAssetId(trashed), "admin"));

    ComponentData foo = createComponent(repositoryId, "foo", "1.0");
    createAsset(repositoryId, foo, "/packages/foo/1.0/foo-1.0-py3-none-any.whl", AssetKind.PACKAGE);
    createAsset(repositoryId, null, "/simple/foo-bar/", AssetKind.INDEX);

    ComponentData signedOnly = createComponent(repositoryId, "signed-only", "1.0");
    createAsset(repositoryId, signedOnly, "/packages/signed-only/1.0/signed_only-1.0.tar.gz.asc",
        AssetKind.PACKAGE_SIGNATURE);
    createAsset(repositoryId, signedOnly, "/packages/signed-only/1.0/signed_only-1.0-py3-none-any.whl.metadata",
        AssetKind.PACKAGE_METADATA);
    ComponentData trashedOnly = createComponent(repositoryId, "trashed-only", "1.0");
    Asset trashedOnlyPackage = createAsset(repositoryId, trashedOnly,
        "/packages/trashed-only/1.0/trashed_only-1.0.tar.gz", AssetKind.PACKAGE);
    commit(session -> session.access(PypiAssetDAO.class).trashAsset(internalAssetId(trashedOnlyPackage), "admin"));
    ComponentData trashedComponent = createComponent(repositoryId, "trashed-component", "1.0");
    createAsset(repositoryId, trashedComponent, "/packages/trashed-component/1.0/trashed_component-1.0.tar.gz",
        AssetKind.PACKAGE);
    commit(session -> session.access(PypiComponentDAO.class)
        .trashComponent(internalComponentId(trashedComponent), "admin"));

    ComponentData elsewhere = createComponent(otherRepositoryId, "foo-bar", "1.0");
    createAsset(otherRepositoryId, elsewhere, "/packages/foo-bar/1.0/foo_bar-1.0-py2-none-any.whl", AssetKind.PACKAGE);
  }

  @DatabaseTest(postgresql = true)
  void listsLivePackagesOfEveryVersionOfTheProjectInTheRepository() {
    assertThat(distributions(repositoryId, "foo-bar")).containsExactlyInAnyOrder(
        "/packages/foo-bar/1.0/foo_bar-1.0-py3-none-any.whl",
        "/packages/foo-bar/1.0/foo_bar-1.0.tar.gz",
        "/packages/foo-bar/2.0/foo_bar-2.0-py3-none-any.whl");
  }

  @DatabaseTest(postgresql = true)
  void matchesOnlyTheExactNormalizedName() {
    assertThat(distributions(repositoryId, "foo")).containsExactly("/packages/foo/1.0/foo-1.0-py3-none-any.whl");
    assertThat(distributions(repositoryId, "foo_bar")).isEmpty();
    assertThat(distributions(repositoryId, "missing")).isEmpty();
  }

  @DatabaseTest(postgresql = true)
  void listsTheSortedNamesOfProjectsWithLiveDistributionsOnce() {
    assertThat(projectNames(repositoryId)).containsExactly("foo", "foo-bar");
    assertThat(projectNames(otherRepositoryId)).containsExactly("foo-bar");
    assertThat(projectNames(createRepository())).isEmpty();
  }

  private List<String> projectNames(final int repository) {
    try (DataSession<?> session = sessionRule.openSession(DEFAULT_DATASTORE_NAME)) {
      return session.access(PypiComponentDAO.class).browseProjectNames(repository, AssetKind.PACKAGE.name(), true);
    }
  }

  private List<String> distributions(final int repository, final String name) {
    try (DataSession<?> session = sessionRule.openSession(DEFAULT_DATASTORE_NAME)) {
      return session.access(PypiAssetDAO.class)
          .browseAssetsInRepositories(Set.of(repository), null, null, DISTRIBUTIONS_FILTER,
              distributionsParams(repository, name), 100, true)
          .stream()
          .map(Asset::path)
          .toList();
    }
  }

  private int createRepository() {
    ContentRepositoryData repository = new ContentRepositoryData();
    repository.setConfigRepositoryId(new EntityUUID(UUID.randomUUID()));
    repository.setAttributes(attributes());
    commit(session -> session.access(PypiContentRepositoryDAO.class).createContentRepository(repository));
    return repository.contentRepositoryId();
  }

  private ComponentData createComponent(final int repository, final String name, final String version) {
    ComponentData component = new ComponentData();
    component.setRepositoryId(repository);
    component.setNamespace("");
    component.setName(name);
    component.setVersion(version);
    component.setNormalizedVersion(version);
    component.setKind("");
    component.setAttributes(attributes());
    commit(session -> session.access(PypiComponentDAO.class).createComponent(component, false, true));
    return component;
  }

  private Asset createAsset(
      final int repository,
      final ComponentData component,
      final String path,
      final AssetKind kind)
  {
    AssetData asset = new AssetData();
    asset.setRepositoryId(repository);
    asset.setComponent(component);
    asset.setPath(path);
    asset.setKind(kind.name());
    asset.setAttributes(attributes());
    asset.setLastUpdated(OffsetDateTime.now());
    commit(session -> session.access(PypiAssetDAO.class).createAsset(asset, false, true));
    return asset;
  }

  private void commit(final Consumer<DataSession<?>> work) {
    try (DataSession<?> session = sessionRule.openSession(DEFAULT_DATASTORE_NAME)) {
      work.accept(session);
      session.getTransaction().commit();
    }
  }

  private static NestedAttributesMap attributes() {
    return new NestedAttributesMap("attributes", new HashMap<>(Map.of()));
  }
}
