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
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;

import java.io.IOException;
import java.io.InputStream;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.annotation.Nullable;
import org.springframework.beans.factory.annotation.Autowired;

import org.sonatype.nexus.common.collect.AttributesMap;
import org.sonatype.nexus.common.template.TemplateHelper;
import org.sonatype.nexus.repository.Facet.Exposed;
import org.sonatype.nexus.repository.FacetSupport;
import org.sonatype.nexus.repository.content.fluent.FluentAsset;
import org.sonatype.nexus.repository.pypi.PyPiAttributes;
import org.sonatype.nexus.repository.pypi.PyPiFormat;
import org.sonatype.nexus.repository.pypi.PyPiInfoUtils;
import org.sonatype.nexus.repository.pypi.datastore.PypiContentFacet;
import org.sonatype.nexus.repository.pypi.internal.PyPiLink;
import org.sonatype.nexus.repository.pypi.internal.SignablePyPiPackage;
import org.sonatype.nexus.repository.view.Content;
import org.sonatype.nexus.repository.view.payloads.StringPayload;
import org.sonatype.nexus.repository.view.payloads.TempBlob;
import org.sonatype.nexus.repository.view.payloads.TempBlobPartPayload;

import com.google.common.hash.Hashing;

import static com.google.common.base.Preconditions.checkNotNull;
import static org.sonatype.nexus.common.entity.Continuations.iterableOf;
import static org.sonatype.nexus.repository.pypi.PyPiAttributes.P_NAME;
import static org.sonatype.nexus.repository.pypi.PyPiAttributes.P_VERSION;
import static org.sonatype.nexus.repository.pypi.PyPiPathUtils.normalizeName;
import static org.sonatype.nexus.common.hash.HashAlgorithm.MD5;
import static org.sonatype.nexus.common.hash.HashAlgorithm.SHA256;
import static org.sonatype.nexus.repository.pypi.datastore.PyPiDataUtils.getChecksum;
import static org.sonatype.nexus.repository.pypi.datastore.internal.ContentPypiPathUtils.packagesPath;
import static org.sonatype.nexus.repository.pypi.internal.PyPiIndexUtils.buildIndexPage;
import static org.sonatype.nexus.repository.pypi.internal.PyPiIndexUtils.buildRootIndexPage;
import static org.sonatype.nexus.repository.pypi.internal.PyPiStorageUtils.validateDigests;
import static org.sonatype.nexus.repository.pypi.internal.PyPiStorageUtils.validateUploadCoordinates;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.sonatype.nexus.repository.pypi.PyPiAttributes.P_SHA256;
import static org.sonatype.nexus.repository.view.Content.CONTENT_ETAG;
import static org.sonatype.nexus.repository.view.ContentTypes.TEXT_HTML;

/**
 * @since 3.29
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
@Exposed
public class PyPiHostedFacet
    extends FacetSupport
{
  private final TemplateHelper templateHelper;

  @Autowired
  public PyPiHostedFacet(final TemplateHelper templateHelper) {
    this.templateHelper = templateHelper;
  }

  /**
   * Stores an uploaded distribution file and its optional signature. The caller keeps ownership of the package and
   * must close it.
   */
  public FluentAsset upload(final SignablePyPiPackage pyPiPackage) {
    return storeWheelAndSignaturePayloads(pyPiPackage.wheelPayload(), pyPiPackage.gpgSignature(),
        pyPiPackage.attributes());
  }

  public Content upload(final String filename,
                        final Map<String, String> attributes,
                        final TempBlobPartPayload payload)
  {
    return savePyPiWheelPayload(filename, attributes, payload).download();
  }

  public Content uploadSignature(
      final String name,
      final String version,
      final TempBlobPartPayload payload)
  {
    return storeGpgSignaturePayload(payload, name, version);
  }

  public String createPackagePath(final String name, final String version, final String filename) {
    final String normalizedName = normalizeName(name);
    return packagesPath(normalizedName, version, filename);
  }

  public Content getPackage(final String packagePath) {
    checkNotNull(packagePath);
    return contentFacet().getPackage(packagePath);
  }

  /**
   * Renders the root page from the projects stored right now. Pages are not cached, so they can never go stale and
   * serving them never writes to a read-only repository.
   */
  public Content getRootIndex() {
    List<PyPiLink> links = contentFacet().projectNames().stream()
        .map(name -> new PyPiLink(name, name + "/"))
        .toList();
    return page(buildRootIndexPage(templateHelper, links));
  }

  /**
   * Renders the page listing the distribution files of a project, or returns {@code null} when there are none.
   */
  @Nullable
  public Content getIndex(final String projectName) {
    String name = normalizeName(checkNotNull(projectName));
    List<PyPiLink> links = contentFacet().distributions(name).stream()
        .map(this::buildPyPiLink)
        .flatMap(Optional::stream)
        .sorted(Comparator.comparing(PyPiLink::file))
        .toList();
    return links.isEmpty() ? null : page(buildIndexPage(templateHelper, name, links));
  }

  /**
   * The page hash is the only validator: deletions change the page without producing a newer file timestamp.
   */
  private static Content page(final String html) {
    Content content = new Content(new StringPayload(html, TEXT_HTML));
    content.getAttributes().set(CONTENT_ETAG, Hashing.sha256().hashString(html, UTF_8).toString());
    return content;
  }

  public Map<String, String> extractMetadata(final TempBlob tempBlob) throws IOException {
    try (InputStream in = tempBlob.get()) {
      return PyPiInfoUtils.extractMetadata(in);
    }
  }

  private PypiContentFacet contentFacet() {
    return facet(PypiContentFacet.class);
  }

  private Optional<PyPiLink> buildPyPiLink(final FluentAsset asset) {
    AttributesMap pypiAttributes = asset.attributes().child(PyPiFormat.NAME);
    String uri = asset.path().startsWith("/") ? asset.path().substring(1) : asset.path();
    String file = uri.substring(uri.lastIndexOf('/') + 1);
    // digests are recorded on the asset when stored; the blob lookup is a fallback costing a query per file
    Optional<String> fragment = Optional.ofNullable(pypiAttributes.get(P_SHA256, String.class))
        .or(() -> getChecksum(asset, SHA256))
        .map(sha256 -> "#sha256=" + sha256)
        .or(() -> getChecksum(asset, MD5).map(md5 -> "#md5=" + md5));
    if (fragment.isEmpty()) {
      return Optional.empty();
    }
    String link = "../../" + uri + fragment.get();
    String requiresPython = pypiAttributes.get(PyPiAttributes.P_REQUIRES_PYTHON, String.class, "");
    return Optional.of(new PyPiLink(file, link,
        requiresPython.isBlank() ? Map.of() : Map.of("data-requires-python", requiresPython)));
  }

  private FluentAsset storeWheelAndSignaturePayloads(
      final TempBlobPartPayload wheelPayload,
      @Nullable final TempBlobPartPayload gpgPayload,
      final Map<String, String> attributes)
  {
    FluentAsset wheelAsset = savePyPiWheelPayload(wheelPayload.getName(), attributes, wheelPayload);
    if (gpgPayload != null) {
      storeGpgSignaturePayload(gpgPayload, attributes.get(P_NAME), attributes.get(P_VERSION));
    }
    return wheelAsset;
  }

  private FluentAsset savePyPiWheelPayload(
      final String filename,
      final Map<String, String> attributes,
      final TempBlobPartPayload wheelPayload)
  {
    checkNotNull(attributes);
    checkNotNull(wheelPayload);

    try (TempBlob tempBlob = wheelPayload.getTempBlob()) {
      String name = attributes.get(P_NAME);
      validateUploadCoordinates(name, attributes.get(P_VERSION), filename);
      validateDigests(attributes, tempBlob);
      return contentFacet().putWheel(filename, attributes, tempBlob, name).markAsCached(wheelPayload);
    }
  }

  private Content storeGpgSignaturePayload(final TempBlobPartPayload gpgPayload,
                                           final String name,
                                           final String version)
  {
    validateUploadCoordinates(name, version, gpgPayload.getName());
    return contentFacet().putWheelSignature(name, version, gpgPayload);
  }
}
