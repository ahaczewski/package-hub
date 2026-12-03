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
package org.sonatype.nexus.repository.pypi.internal;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

import org.sonatype.nexus.common.collect.AttributesMap;
import org.sonatype.nexus.common.hash.HashAlgorithm;
import org.sonatype.nexus.repository.IllegalOperationException;
import org.sonatype.nexus.repository.view.PartPayload;
import org.sonatype.nexus.repository.view.payloads.TempBlob;

import com.google.common.collect.ImmutableList;
import com.google.common.io.CharStreams;
import org.apache.commons.lang3.StringUtils;

import static com.google.common.base.Preconditions.checkNotNull;
import static org.sonatype.nexus.common.hash.HashAlgorithm.MD5;
import static org.sonatype.nexus.common.hash.HashAlgorithm.SHA1;
import static org.sonatype.nexus.common.hash.HashAlgorithm.SHA256;
import static org.sonatype.nexus.repository.pypi.PyPiAttributes.P_NAME;
import static org.sonatype.nexus.repository.pypi.PyPiPathUtils.normalizeName;
import static org.sonatype.nexus.repository.view.Content.CONTENT_ETAG;

/**
 * @since 3.29
 */
public class PyPiStorageUtils
{
  private static final Pattern PROJECT_NAME =
      Pattern.compile("^([A-Z0-9]|[A-Z0-9][A-Z0-9._-]*[A-Z0-9])$", Pattern.CASE_INSENSITIVE);

  public static final List<HashAlgorithm> HASH_ALGORITHMS = ImmutableList.of(SHA1, SHA256, MD5);

  private static final Map<String, HashAlgorithm> DIGEST_FIELDS = Map.of("md5_digest", MD5, "sha256_digest", SHA256);

  /**
   * Checks the digests a client sent along with an upload against the received content.
   *
   * @throws IllegalOperationException if a sent digest does not match
   */
  public static void validateDigests(final Map<String, String> attributes, final TempBlob tempBlob) {
    DIGEST_FIELDS.forEach((field, algorithm) -> {
      String expectedDigest = attributes.get(field);
      if (StringUtils.isNotBlank(expectedDigest)) {
        String actualDigest = tempBlob.getHashes().get(algorithm).toString();
        if (!expectedDigest.trim().equalsIgnoreCase(actualDigest)) {
          throw new IllegalOperationException(
              "Digests do not match, found: " + actualDigest + ", expected: " + expectedDigest);
        }
      }
    });
  }

  /**
   * Rejects uploads whose coordinates could not form a valid PyPI project or would escape the package directory.
   *
   * @throws IllegalOperationException when the name is not a PEP 508 project name, or the version or filename is
   *                                   blank or contains a path separator or "..".
   */
  public static void validateUploadCoordinates(
      @Nullable final String name,
      @Nullable final String version,
      @Nullable final String filename)
  {
    if (name == null || !PROJECT_NAME.matcher(name).matches()) {
      throw new IllegalOperationException("Invalid project name: " + name);
    }
    requirePathSegment("version", version);
    requirePathSegment("filename", filename);
  }

  private static void requirePathSegment(final String field, @Nullable final String value) {
    if (StringUtils.isBlank(value) || value.contains("/") || value.contains("\\") || value.contains("..")) {
      throw new IllegalOperationException("Invalid " + field + ": " + value);
    }
  }

  /**
   * Adds the attribute from the payload to the attribute map. If an attribute with the same name already exists, the
   * content is concatenated with a newline.
   */
  public static void addAttribute(final Map<String, String> attributes, final PartPayload payload) throws IOException {
    checkNotNull(attributes);
    checkNotNull(payload);
    try (Reader reader = new BufferedReader(new InputStreamReader(payload.openInputStream(), StandardCharsets.UTF_8))) {
      String fieldName = payload.getFieldName();
      String newValue = CharStreams.toString(reader);
      String oldValue = attributes.get(payload.getFieldName());
      if (StringUtils.isNotBlank(oldValue)) {
        newValue = oldValue + "\n" + newValue;
      }
      attributes.put(fieldName, newValue);
    }
  }

  public static void mayAddEtag(final AttributesMap attributesMap, final String hashCode) {
    if (attributesMap.contains(CONTENT_ETAG)) {
      return;
    }

    if (hashCode != null) {
      attributesMap.set(CONTENT_ETAG, "{SHA1{" + hashCode + "}}");
    }
  }

  /**
   * We supply all variants of the name. According to pep-503 '-', '.' and '_' are to be treated equally.
   * This allows searching for this component to be found using any combination of the substituted characters.
   * When using only this technique and not parsing the actual metadata stored in the package, the original name
   * (if it contained multiple special characters) would not be accounted for in search.
   *
   * @param name       of the component to be saved
   */
  public static Map<String, String> getNameAttributes(final String name) {
    Map<String, String> nameAttributes = new HashMap<>();
    nameAttributes.put(P_NAME, name);
    nameAttributes.put("name_dash", normalizeName(name, "-"));
    nameAttributes.put("name_dot", normalizeName(name, "."));
    nameAttributes.put("name_underscore", normalizeName(name, "_"));
    return nameAttributes;
  }
}
