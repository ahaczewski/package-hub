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
package org.sonatype.nexus.repository.npm.internal.search.v1;

import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

import org.sonatype.nexus.repository.FacetSupport;
import org.sonatype.nexus.repository.search.AssetSearchResult;
import org.sonatype.nexus.repository.search.ComponentSearchResult;
import org.sonatype.nexus.repository.search.SearchRequest;
import org.sonatype.nexus.repository.search.SearchService;
import org.sonatype.nexus.repository.search.SortDirection;
import org.sonatype.nexus.repository.view.Content;
import org.sonatype.nexus.repository.view.ContentTypes;
import org.sonatype.nexus.repository.view.Parameters;
import org.sonatype.nexus.repository.view.payloads.StringPayload;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import static com.google.common.base.Preconditions.checkNotNull;
import static java.util.stream.Collectors.toList;

/**
 * Answers {@code npm search} for a hosted repository from the component search index, one result per package at its
 * latest version.
 *
 * @since 3.7
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class NpmSearchFacetHosted
    extends FacetSupport
    implements NpmSearchFacet
{
  private final SearchService searchService;

  private final NpmSearchParameterExtractor npmSearchParameterExtractor;

  private final NpmSearchResponseFactory npmSearchResponseFactory;

  private final NpmSearchResponseMapper npmSearchResponseMapper;

  private final int v1SearchMaxResults;

  @Autowired
  public NpmSearchFacetHosted(
      final SearchService searchService,
      final NpmSearchParameterExtractor npmSearchParameterExtractor,
      final NpmSearchResponseFactory npmSearchResponseFactory,
      final NpmSearchResponseMapper npmSearchResponseMapper,
      @Value("${nexus.npm.v1SearchMaxResults:250}") final int v1SearchMaxResults)
  {
    this.searchService = checkNotNull(searchService);
    this.npmSearchParameterExtractor = checkNotNull(npmSearchParameterExtractor);
    this.npmSearchResponseFactory = checkNotNull(npmSearchResponseFactory);
    this.npmSearchResponseMapper = checkNotNull(npmSearchResponseMapper);
    this.v1SearchMaxResults = v1SearchMaxResults;
  }

  @Override
  public Content searchV1(final Parameters parameters) throws IOException {
    String text = npmSearchParameterExtractor.extractText(parameters);
    int size = npmSearchParameterExtractor.extractSize(parameters);
    int from = npmSearchParameterExtractor.extractFrom(parameters);

    // the npm registry answers a search without text with no results
    NpmSearchResponse response = text.isEmpty()
        ? npmSearchResponseFactory.buildEmptyResponse()
        : npmSearchResponseFactory.buildResponseForResults(latestTarballs(text), size, from);

    String content = npmSearchResponseMapper.writeString(response);
    return new Content(new StringPayload(content, ContentTypes.APPLICATION_JSON));
  }

  private List<AssetSearchResult> latestTarballs(final String text) {
    // one row per package, the one with the highest version, so every version counts once against the limit
    SearchRequest request = SearchRequest.builder()
        .searchFilter("keyword", text)
        .repository(getRepository().getName())
        .includeAssets()
        .distinctNameAndNamespace()
        .sortField("version")
        .sortDirection(SortDirection.DESC)
        .limit(v1SearchMaxResults)
        .build();

    return searchService.search(request).getSearchResults().stream()
        .map(NpmSearchFacetHosted::tarball)
        .filter(Objects::nonNull)
        .collect(toList());
  }

  private static AssetSearchResult tarball(final ComponentSearchResult component) {
    Collection<AssetSearchResult> assets = component.getAssets();
    return assets == null ? null : assets.stream()
        .filter(asset -> asset.getPath() != null && asset.getPath().endsWith(".tgz"))
        .findFirst()
        .orElse(null);
  }
}
