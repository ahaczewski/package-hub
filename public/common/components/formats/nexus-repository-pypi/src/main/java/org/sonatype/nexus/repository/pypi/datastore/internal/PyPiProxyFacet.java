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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.sonatype.nexus.common.template.TemplateHelper;
import org.sonatype.nexus.repository.cache.CacheController;
import org.sonatype.nexus.repository.content.facet.ContentProxyFacetSupport;
import org.sonatype.nexus.repository.content.fluent.FluentAsset;
import org.sonatype.nexus.repository.pypi.AssetKind;
import org.sonatype.nexus.repository.pypi.PyPiFormat;
import org.sonatype.nexus.repository.pypi.PyPiPathUtils;
import org.sonatype.nexus.repository.pypi.datastore.PypiContentFacet;
import org.sonatype.nexus.repository.pypi.internal.PyPiLink;
import org.sonatype.nexus.repository.view.Content;
import org.sonatype.nexus.repository.view.Context;
import org.sonatype.nexus.repository.view.Request;
import org.sonatype.nexus.repository.view.Response;
import org.sonatype.nexus.repository.view.ViewFacet;
import org.sonatype.nexus.repository.view.matchers.token.TokenMatcher;
import org.sonatype.nexus.repository.view.payloads.BytesPayload;
import org.sonatype.nexus.repository.view.payloads.TempBlob;

import com.google.common.base.Throwables;
import org.apache.http.HttpHeaders;
import org.apache.http.HttpResponse;
import org.apache.http.client.HttpClient;
import org.apache.http.client.methods.HttpRequestBase;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Objects.requireNonNull;
import static org.sonatype.nexus.repository.pypi.PyPiPathUtils.normalizeName;
import static org.sonatype.nexus.repository.http.HttpMethods.GET;
import static org.sonatype.nexus.repository.pypi.AssetKind.INDEX;
import static org.sonatype.nexus.repository.pypi.AssetKind.PACKAGE;
import static org.sonatype.nexus.repository.pypi.AssetKind.ROOT_INDEX;
import static org.sonatype.nexus.repository.pypi.PyPiAttributes.P_ASSET_KIND;
import static org.sonatype.nexus.repository.pypi.PyPiPathUtils.matcherState;
import static org.sonatype.nexus.repository.pypi.PyPiPathUtils.name;
import static org.sonatype.nexus.repository.pypi.PyPiPathUtils.path;
import static org.sonatype.nexus.repository.pypi.datastore.PyPiDataUtils.setLastModified;
import static org.sonatype.nexus.repository.pypi.datastore.internal.ContentPypiPathUtils.indexPath;
import static org.sonatype.nexus.repository.pypi.datastore.internal.ContentPypiPathUtils.indexUriPath;
import static org.sonatype.nexus.repository.pypi.datastore.internal.ContentPypiPathUtils.sidecarSuffix;
import static org.sonatype.nexus.repository.pypi.internal.PyPiFileUtils.extractFilenameFromPath;
import static org.sonatype.nexus.repository.pypi.internal.PyPiIndexUtils.buildIndexPage;
import static org.sonatype.nexus.repository.pypi.internal.PyPiIndexUtils.buildRootIndexPage;
import static org.sonatype.nexus.repository.pypi.internal.PyPiIndexUtils.extractLinksFromIndex;
import static org.sonatype.nexus.repository.pypi.internal.PyPiIndexUtils.makeIndexLinksNexusPaths;
import static org.sonatype.nexus.repository.pypi.internal.PyPiIndexUtils.makeRootIndexRelative;
import static org.sonatype.nexus.repository.pypi.internal.PyPiIndexUtils.validateIndexLinks;
import static org.sonatype.nexus.repository.view.ContentTypes.TEXT_HTML;

/**
 * PyPI proxy facet.
 * <p>
 * Project pages are stored as fetched, so that the upstream location of each file stays known, and are rewritten to
 * point at this repository when served. Files next to a distribution ({@code .metadata} per PEP 658, {@code .asc})
 * are resolved through the link of the distribution they belong to.
 *
 * @since 3.29
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class PyPiProxyFacet
    extends ContentProxyFacetSupport
{
  private final TemplateHelper templateHelper;

  @Autowired
  public PyPiProxyFacet(final TemplateHelper templateHelper) {
    this.templateHelper = requireNonNull(templateHelper);
  }

  @Nullable
  @Override
  protected Content getCachedContent(final Context context) {
    TokenMatcher.State state = matcherState(context);
    return switch (getAssetKind(context)) {
      case ROOT_INDEX -> content().getAsset(indexPath()).map(FluentAsset::download).orElse(null);
      case INDEX -> rewriteIndex(normalizeName(name(state)));
      case PACKAGE -> content().getAsset(path(state)).map(FluentAsset::download).orElse(null);
      default -> throw new IllegalStateException();
    };
  }

  @Override
  @Nullable
  protected Content fetch(final Context context, final Content stale) throws IOException {
    try {
      return super.fetch(context, stale);
    }
    catch (NonResolvablePackageException ex) {
      log.warn("Failed to resolve package {}", ex.getMessage());
      return null;
    }
  }

  @Override
  protected Content store(final Context context, final Content content) throws IOException {
    TokenMatcher.State state = matcherState(context);
    return switch (getAssetKind(context)) {
      case ROOT_INDEX -> putRootIndex(content);
      case INDEX -> putIndex(normalizeName(name(state)), content);
      case PACKAGE -> {
        String path = path(state);
        yield sidecarSuffix(path).isPresent() ? putSidecar(path, content) : putPackage(path, content);
      }
      default -> throw new IllegalStateException();
    };
  }

  @Override
  protected String getUrl(@Nonnull final Context context) {
    return switch (getAssetKind(context)) {
      case ROOT_INDEX -> indexUriPath();
      case INDEX -> indexUriPath(normalizeName(name(matcherState(context))));
      case PACKAGE -> getPackageUrl(context);
      default -> throw new IllegalStateException();
    };
  }

  @Override
  protected HttpResponse execute(final Context context, final HttpClient client, final HttpRequestBase request)
      throws IOException
  {
    return super.execute(context, RemoteHostCredentials.limitTo(client, getRemoteUrl().getHost()), request);
  }

  @Override
  protected HttpRequestBase buildFetchHttpRequest(final URI uri, final Context context) {
    HttpRequestBase request = super.buildFetchHttpRequest(uri, context);
    AssetKind assetKind = getAssetKind(context);
    if (INDEX == assetKind || ROOT_INDEX == assetKind) {
      // indexes are parsed as PEP 503 HTML, never let the upstream negotiate PEP 691 JSON
      request.setHeader(HttpHeaders.ACCEPT, TEXT_HTML);
    }
    return request;
  }

  @Nonnull
  @Override
  protected CacheController getCacheController(@Nonnull final Context context) {
    return cacheControllerHolder.require(getAssetKind(context).getCacheType());
  }

  @Nullable
  private Content rewriteIndex(final String name) {
    Optional<FluentAsset> asset = content().getAsset(indexPath(name));
    if (asset.isEmpty()) {
      return null;
    }
    Content content = asset.get().download();
    try (InputStream inputStream = content.openInputStream()) {
      List<PyPiLink> links = makeIndexLinksNexusPaths(name, inputStream);
      String html = buildIndexPage(templateHelper, name, links);
      Content newContent = new Content(new BytesPayload(html.getBytes(UTF_8), TEXT_HTML));
      content.getAttributes().forEach(e -> newContent.getAttributes().set(e.getKey(), e.getValue()));
      return newContent;
    }
    catch (Exception e) {
      log.warn("An error occurred re-writing the index for package {}", name, log.isDebugEnabled() ? e : null);
      return null;
    }
  }

  private Content putPackage(final String path, final Content content) throws IOException {
    try (TempBlob tempBlob = content().getTempBlob(content)) {
      return content().savePackage(path, tempBlob).markAsCached(content).download();
    }
  }

  private Content putSidecar(final String path, final Content content) {
    try (TempBlob tempBlob = content().getTempBlob(content)) {
      return content().saveSidecar(path, tempBlob).markAsCached(content).download();
    }
  }

  @Nullable
  private Content putIndex(final String name, final Content content) throws IOException {
    String html;
    try (InputStream inputStream = content.openInputStream()) {
      html = new String(inputStream.readAllBytes(), UTF_8);
    }
    if (!validateIndexLinks(name, extractLinksFromIndex(html))) {
      log.debug("Index of {} does not list any of its files, not caching it", name);
      return null;
    }
    storeHtmlPage(content, html, INDEX, indexPath(name));
    return rewriteIndex(name);
  }

  private Content putRootIndex(final Content content) throws IOException {
    try (InputStream inputStream = content.openInputStream()) {
      List<PyPiLink> links = makeRootIndexRelative(inputStream);
      String indexPage = buildRootIndexPage(templateHelper, links);
      return storeHtmlPage(content, indexPage, ROOT_INDEX, indexPath());
    }
  }

  private Content storeHtmlPage(
      final Content content,
      final String html,
      final AssetKind assetKind,
      final String path) throws IOException
  {
    try (TempBlob tempBlob = content().getTempBlob(new ByteArrayInputStream(html.getBytes(UTF_8)), TEXT_HTML)) {
      setLastModified(content);
      return content().saveAsset(path, assetKind.name(), tempBlob)
          .withAttribute(PyPiFormat.NAME, Map.of(P_ASSET_KIND, assetKind.name()))
          .markAsCached(content)
          .download();
    }
  }

  /**
   * Retrieves the remote URL of a file using the upstream project page.
   */
  private String getPackageUrl(final Context context) {
    String requestPath = context.getRequest().getPath();
    String packageName = normalizeName(PyPiPathUtils.packageNameFromPath(requestPath));
    String filename = extractFilenameFromPath(requestPath);
    Optional<String> suffix = sidecarSuffix(filename);
    String distribution = suffix
        .map(s -> filename.substring(0, filename.length() - s.length()))
        .orElse(filename);

    PyPiLink link = getExistingPackageLink(packageName, distribution)
        .orElseGet(() -> cachePackageRootMetadataAndRetrieveLink(context, packageName, distribution));
    if (link == null) {
      throw new NonResolvablePackageException(
          "Unable to find reference for " + filename + " in package " + packageName);
    }

    URI remoteUrl = getRemoteUrl();
    if (!remoteUrl.getPath().endsWith("/")) {
      remoteUrl = URI.create(remoteUrl + "/");
    }
    String url = remoteUrl.resolve(indexUriPath(packageName)).resolve(link.link()).toString();
    int hashIndex = url.indexOf('#');
    return (hashIndex == -1 ? url : url.substring(0, hashIndex)) + suffix.orElse("");
  }

  /**
   * Finds the upstream link of a distribution file in the cached project page.
   */
  private Optional<PyPiLink> getExistingPackageLink(final String packageName, final String filename) {
    Optional<FluentAsset> asset = content().getAsset(indexPath(packageName));
    if (asset.isEmpty()) {
      return Optional.empty();
    }
    try (InputStream in = asset.get().download().openInputStream()) {
      return extractLinksFromIndex(in).stream().filter(link -> filename.equals(link.file())).findFirst();
    }
    catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @Nullable
  private PyPiLink cachePackageRootMetadataAndRetrieveLink(
      final Context context,
      final String packageName,
      final String filename)
  {
    try {
      tryCachingPackageIndex(packageName, context);
      return getExistingPackageLink(packageName, filename).orElse(null);
    }
    catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private void tryCachingPackageIndex(final String packageName, final Context context) throws IOException {
    try {
      Request getRequest = new Request.Builder().action(GET).path('/' + indexUriPath(packageName)).build();
      Response response = getRepository().facet(ViewFacet.class).dispatch(getRequest, context);
      if (!response.getStatus().isSuccessful()) {
        log.debug("Could not retrieve package {}", packageName);
      }
    }
    catch (IOException e) {
      throw e;
    }
    catch (Exception e) {
      Throwables.throwIfUnchecked(e);
      throw new IOException(e);
    }
  }

  private static AssetKind getAssetKind(final Context context) {
    return context.getAttributes().require(AssetKind.class);
  }

  private PypiContentFacet content() {
    return getRepository().facet(PypiContentFacet.class);
  }

  /**
   * Thrown when a requested file is not listed on its project page.
   */
  private static class NonResolvablePackageException
      extends RuntimeException
  {
    private static final long serialVersionUID = 4744330472156130441L;

    NonResolvablePackageException(final String message) {
      super(message);
    }
  }
}
