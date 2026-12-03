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

import java.util.Date;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import org.sonatype.nexus.repository.npm.internal.NpmFormat;
import org.sonatype.nexus.repository.search.AssetSearchResult;

import org.joda.time.DateTime;
import org.springframework.stereotype.Component;

import static java.util.Arrays.asList;
import static java.util.Collections.emptyList;
import static org.sonatype.nexus.repository.npm.internal.NpmAttributes.P_AUTHOR;
import static org.sonatype.nexus.repository.npm.internal.NpmAttributes.P_BUGS_URL;
import static org.sonatype.nexus.repository.npm.internal.NpmAttributes.P_DESCRIPTION;
import static org.sonatype.nexus.repository.npm.internal.NpmAttributes.P_HOMEPAGE;
import static org.sonatype.nexus.repository.npm.internal.NpmAttributes.P_KEYWORDS;
import static org.sonatype.nexus.repository.npm.internal.NpmAttributes.P_NAME;
import static org.sonatype.nexus.repository.npm.internal.NpmAttributes.P_REPOSITORY_URL;
import static org.sonatype.nexus.repository.npm.internal.NpmAttributes.P_VERSION;

/**
 * Reads the package.json fields a v1 search result needs from the attributes of a tarball asset.
 *
 * @since 3.7
 */
@Component
public class NpmSearchHitExtractor
{
  @Nullable
  public String extractName(final AssetSearchResult hit) {
    return npmAttribute(hit, P_NAME);
  }

  @Nullable
  public String extractVersion(final AssetSearchResult hit) {
    return npmAttribute(hit, P_VERSION);
  }

  @Nullable
  public String extractDescription(final AssetSearchResult hit) {
    return npmAttribute(hit, P_DESCRIPTION);
  }

  @Nullable
  public String extractAuthorName(final AssetSearchResult hit) {
    return parseAuthorName(npmAttribute(hit, P_AUTHOR));
  }

  @Nullable
  public String extractAuthorEmail(final AssetSearchResult hit) {
    return parseAuthorEmail(npmAttribute(hit, P_AUTHOR));
  }

  public List<String> extractKeywords(final AssetSearchResult hit) {
    String keywords = npmAttribute(hit, P_KEYWORDS);
    if (keywords == null || keywords.isBlank()) {
      return emptyList();
    }
    return asList(keywords.trim().split("\\s+"));
  }

  @Nullable
  public String extractHomepage(final AssetSearchResult hit) {
    return npmAttribute(hit, P_HOMEPAGE);
  }

  @Nullable
  public String extractRepositoryUrl(final AssetSearchResult hit) {
    return npmAttribute(hit, P_REPOSITORY_URL);
  }

  @Nullable
  public String extractBugsUrl(final AssetSearchResult hit) {
    return npmAttribute(hit, P_BUGS_URL);
  }

  @Nullable
  public DateTime extractLastModified(final AssetSearchResult hit) {
    Date lastModified = hit.getLastModified();
    return lastModified == null ? null : new DateTime(lastModified);
  }

  @Nullable
  private static String npmAttribute(final AssetSearchResult hit, final String name) {
    Map<String, Object> attributes = hit.getAttributes();
    if (attributes != null && attributes.get(NpmFormat.NAME) instanceof Map<?, ?> npm
        && npm.get(name) instanceof String value) {
      return value;
    }
    return null;
  }

  /**
   * The author is a {@code name <email> (url)} string; hosted packages have no npm username, so the name stands in.
   */
  @Nullable
  private static String parseAuthorName(@Nullable final String author) {
    if (author == null) {
      return null;
    }
    int endIndex = author.indexOf('<');
    if (endIndex == -1) {
      endIndex = author.indexOf('(');
    }
    String username = (endIndex == -1 ? author : author.substring(0, endIndex)).trim();
    return username.isEmpty() ? null : username;
  }

  @Nullable
  private static String parseAuthorEmail(@Nullable final String author) {
    if (author == null) {
      return null;
    }
    int startIndex = author.indexOf('<');
    int endIndex = startIndex == -1 ? -1 : author.indexOf('>', startIndex);
    if (endIndex == -1) {
      return null;
    }
    String email = author.substring(startIndex + 1, endIndex).trim();
    return email.isEmpty() ? null : email;
  }
}
