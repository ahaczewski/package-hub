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
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import javax.annotation.Nullable;
import org.springframework.beans.factory.annotation.Autowired;

import org.sonatype.nexus.common.hash.HashAlgorithm;
import org.sonatype.nexus.repository.config.WritePolicy;
import org.sonatype.nexus.repository.content.Asset;
import org.sonatype.nexus.repository.content.AssetBlob;
import org.sonatype.nexus.repository.content.facet.ContentFacetSupport;
import org.sonatype.nexus.repository.content.fluent.FluentAsset;
import org.sonatype.nexus.repository.content.fluent.FluentComponent;
import org.sonatype.nexus.repository.content.fluent.FluentQuery;
import org.sonatype.nexus.repository.content.store.FormatStoreManager;
import org.sonatype.nexus.repository.pypi.AssetKind;
import org.sonatype.nexus.repository.pypi.PyPiFormat;
import org.sonatype.nexus.repository.pypi.datastore.PypiContentFacet;
import org.sonatype.nexus.repository.pypi.datastore.internal.store.PypiComponentStore;
import org.sonatype.nexus.repository.view.Content;
import org.sonatype.nexus.repository.view.Payload;
import org.sonatype.nexus.repository.view.payloads.TempBlob;
import org.sonatype.nexus.repository.view.payloads.TempBlobPartPayload;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;

import static com.google.common.base.Preconditions.checkNotNull;
import static org.sonatype.nexus.common.entity.Continuations.iterableOf;
import static org.sonatype.nexus.common.entity.Continuations.streamOf;
import static org.sonatype.nexus.repository.pypi.AssetKind.PACKAGE_SIGNATURE;
import static org.sonatype.nexus.repository.pypi.AssetKind.ROOT_INDEX;
import static org.sonatype.nexus.repository.pypi.PyPiAttributes.P_NAME;
import static org.sonatype.nexus.repository.pypi.PyPiInfoUtils.extractMetadata;
import static org.sonatype.nexus.repository.pypi.datastore.internal.ContentPypiPathUtils.SIDECAR_SUFFIXES;
import static org.sonatype.nexus.repository.pypi.datastore.internal.ContentPypiPathUtils.sidecarSuffix;
import static org.sonatype.nexus.repository.pypi.internal.PyPiFileUtils.extractFilenameFromPath;
import static org.sonatype.nexus.repository.pypi.internal.PyPiFileUtils.extractNameFromFilename;
import static org.sonatype.nexus.repository.pypi.internal.PyPiFileUtils.extractVersionFromFilename;
import static org.sonatype.nexus.repository.pypi.PyPiAttributes.P_SHA256;
import static org.sonatype.nexus.repository.pypi.PyPiAttributes.P_SUMMARY;
import static org.sonatype.nexus.repository.pypi.PyPiAttributes.P_VERSION;
import static org.sonatype.nexus.repository.pypi.PyPiPathUtils.normalizeName;
import static org.sonatype.nexus.repository.pypi.datastore.PyPiDataUtils.copyFormatAttributes;
import static org.sonatype.nexus.repository.pypi.datastore.PyPiDataUtils.setFormatAttribute;
import static org.sonatype.nexus.repository.pypi.datastore.internal.ContentPypiPathUtils.indexPath;
import static org.sonatype.nexus.repository.pypi.datastore.internal.ContentPypiPathUtils.packagesPath;
import static org.sonatype.nexus.repository.pypi.internal.PyPiStorageUtils.HASH_ALGORITHMS;
import static org.sonatype.nexus.repository.pypi.internal.PyPiStorageUtils.getNameAttributes;
import static org.sonatype.nexus.repository.pypi.internal.PyPiStorageUtils.mayAddEtag;
import static org.sonatype.nexus.repository.pypi.PyPiAttributes.P_ASSET_KIND;

/**
 * @since 3.29
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
@Qualifier(PyPiFormat.NAME)
public class PypiContentFacetImpl
    extends ContentFacetSupport
    implements PypiContentFacet
{
  @Autowired
  public PypiContentFacetImpl(
      @Qualifier(PyPiFormat.NAME) final FormatStoreManager formatStoreManager)
  {
    super(formatStoreManager);
  }

  /**
   * Only distribution files are bound by the write policy; index pages are generated by the repository itself.
   */
  @Override
  protected WritePolicy writePolicy(final Asset asset) {
    String kind = asset.kind();
    boolean distribution = AssetKind.PACKAGE.name().equals(kind) || PACKAGE_SIGNATURE.name().equals(kind)
        || AssetKind.PACKAGE_METADATA.name().equals(kind);
    return distribution ? super.writePolicy(asset) : WritePolicy.ALLOW;
  }

  @Override
  public Iterable<FluentAsset> browseAssets() {
    return iterableOf(assets()::browse);
  }

  @Override
  public Optional<FluentAsset> getAsset(final String path) {
    checkNotNull(path);
    return assets().path(path).find();
  }

  @Override
  public boolean delete(final String path) {
    checkNotNull(path);
    return assets().path(path).find().map(FluentAsset::delete).orElse(false);
  }

  @Override
  public FluentAsset saveAsset(
      final String packagePath,
      final FluentComponent component,
      final String assetKind,
      final TempBlob tempBlob)
  {
    checkNotNull(packagePath);
    checkNotNull(component);
    checkNotNull(assetKind);
    checkNotNull(tempBlob);

    return assets()
        .path(packagePath)
        .kind(assetKind)
        .component(component)
        .blob(tempBlob)
        .save();
  }

  @Override
  public FluentAsset saveAsset(final String packagePath, final String assetKind, final TempBlob tempBlob) {
    checkNotNull(packagePath);
    checkNotNull(assetKind);
    checkNotNull(tempBlob);

    return assets()
        .path(packagePath)
        .kind(assetKind)
        .blob(tempBlob)
        .save();
  }

  // the subquery matches the (repository_id, namespace, name, version) component index
  static final String DISTRIBUTIONS_FILTER =
      "kind = #{filterParams.kind} AND component_id IN (SELECT component_id FROM pypi_component"
          + " WHERE repository_id = #{filterParams.repositoryId} AND namespace = '' AND name = #{filterParams.name})";

  static Map<String, Object> distributionsParams(final int repositoryId, final String normalizedName) {
    return Map.of("kind", AssetKind.PACKAGE.name(), "repositoryId", repositoryId, "name", normalizedName);
  }

  @Override
  public List<FluentAsset> distributions(final String normalizedName) {
    Map<String, Object> params = distributionsParams(contentRepositoryId(), normalizedName);
    return streamOf(assets().byFilter(DISTRIBUTIONS_FILTER, params)::browse).toList();
  }

  @Override
  public List<String> projectNames() {
    return ((PypiComponentStore) stores().componentStore).projectNames(contentRepositoryId());
  }

  @Override
  public FluentComponent findOrCreateComponent(
      final String name,
      final String version,
      final String normalizedName)
  {
    checkNotNull(name);
    checkNotNull(version);
    checkNotNull(normalizedName);

    FluentComponent component = components().name(normalizedName).version(version).getOrCreate();
    copyFormatAttributes(component, getNameAttributes(name));
    return component;
  }

  @Override
  public TempBlob getTempBlob(final Payload payload) {
    checkNotNull(payload);
    return blobs().ingest(payload, HASH_ALGORITHMS);
  }

  @Override
  public TempBlob getTempBlob(final InputStream content, @Nullable final String contentType) {
    return blobs().ingest(content, contentType, HASH_ALGORITHMS);
  }

  @Override
  public FluentAsset putWheel(
      final String filename, final Map<String, String> attributes, final TempBlob tempBlob, final String name)
  {
    checkNotNull(filename);
    checkNotNull(attributes);
    checkNotNull(tempBlob);
    checkNotNull(name);

    String version = checkNotNull(attributes.get(P_VERSION));
    String normalizedName = normalizeName(name);
    String packagePath = createPackagePath(name, version, filename);

    FluentComponent component = findOrCreateComponent(name, version, normalizedName);
    if (attributes.get(P_SUMMARY) != null) {
      setFormatAttribute(component, P_SUMMARY, attributes.get(P_SUMMARY));
    }
    setFormatAttribute(component, P_VERSION, version);

    FluentAsset asset = saveAsset(packagePath, component, AssetKind.PACKAGE.name(), tempBlob);
    setFormatAttribute(asset, P_ASSET_KIND, AssetKind.PACKAGE.name());
    setFormatAttribute(asset, P_SHA256, sha256(tempBlob));
    copyFormatAttributes(asset, attributes);

    return asset;
  }

  @Override
  public FluentAsset savePackage(final String path, final TempBlob tempBlob) throws IOException {
    checkNotNull(path);
    checkNotNull(tempBlob);

    Map<String, String> attributes;
    try (InputStream is = tempBlob.get()) {
      attributes = new HashMap<>(extractMetadata(is));
    }
    String filename = extractFilenameFromPath(path);
    attributes.computeIfAbsent(P_NAME, key -> extractNameFromFilename(filename));
    attributes.computeIfAbsent(P_VERSION, key -> extractVersionFromFilename(filename));
    attributes.put(P_ASSET_KIND, AssetKind.PACKAGE.name());
    attributes.put(P_SHA256, sha256(tempBlob));

    String name = attributes.get(P_NAME);
    String version = attributes.get(P_VERSION);
    FluentComponent component = findOrCreateComponent(name, version, normalizeName(name));
    setFormatAttribute(component, P_VERSION, version);
    if (attributes.get(P_SUMMARY) != null) {
      setFormatAttribute(component, P_SUMMARY, attributes.get(P_SUMMARY));
    }

    return saveAsset(path, component, AssetKind.PACKAGE.name(), tempBlob)
        .withAttribute(PyPiFormat.NAME, attributes);
  }

  @Override
  public FluentAsset saveSidecar(final String path, final TempBlob tempBlob) {
    checkNotNull(path);
    checkNotNull(tempBlob);

    String suffix = sidecarSuffix(path).orElseThrow(() -> new IllegalArgumentException("Not a sidecar: " + path));
    AssetKind assetKind = SIDECAR_SUFFIXES.get(suffix);
    String filename = extractFilenameFromPath(path);
    String distribution = filename.substring(0, filename.length() - suffix.length());
    String name = normalizeName(extractNameFromFilename(distribution));
    FluentComponent component = findOrCreateComponent(name, extractVersionFromFilename(distribution), name);

    return saveAsset(path, component, assetKind.name(), tempBlob)
        .withAttribute(PyPiFormat.NAME, Map.of(P_ASSET_KIND, assetKind.name()));
  }

  @Override
  public Content getPackage(final String packagePath) {
    checkNotNull(packagePath);

    FluentAsset asset = getAsset(packagePath).orElse(null);
    if (asset == null) {
      return null;
    }
    AssetBlob blob = asset.blob().orElse(null);
    if (blob == null) {
      return null;
    }

    Content content = asset.download();
    mayAddEtag(content.getAttributes(), blob.checksums().get(HashAlgorithm.SHA1.name()));
    return content;
  }

  @Override
  public Content putWheelSignature(
      final String name,
      final String version,
      final TempBlobPartPayload gpgPayload)
  {
    checkNotNull(name);
    checkNotNull(version);
    checkNotNull(gpgPayload);

    FluentComponent component = components().name(name).version(version).find()
        .orElseGet(() -> findOrCreateComponent(name, version, normalizeName(name)));

    return saveAsset(
        createPackagePath(name, version, gpgPayload.getName()),
        component,
        PACKAGE_SIGNATURE.name(),
        gpgPayload.getTempBlob()).markAsCached(gpgPayload).download();
  }

  private static String sha256(final TempBlob tempBlob) {
    return tempBlob.getHashes().get(HashAlgorithm.SHA256).toString();
  }

  private String createPackagePath(final String name, final String version, final String filename) {
    final String normalizedName = normalizeName(name);
    return packagesPath(normalizedName, version, filename);
  }
}
