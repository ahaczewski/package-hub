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
package org.sonatype.nexus.repository.docker.internal;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

/**
 * Parses and builds registry paths. Names, tags and digests are validated here with the grammar of the OCI
 * distribution spec, so nothing outside it ever reaches storage paths.
 */
public final class DockerPaths
{
  public static final String P_IMAGE_NAME = "imageName";

  public static final String P_IMAGE_TAG = "imageTag";

  public static final String P_CONTENT_DIGEST = "content_digest";

  public static final String P_SUBJECT = "subject";

  public static final String P_ARTIFACT_TYPE = "artifactType";

  public static final String P_MEDIA_TYPE = "mediaType";

  /**
   * Request attribute with the path prefix the client used to reach the repository, e.g. {@code /v2/my-repo}.
   */
  public static final String PREFIX_ATTR = DockerPaths.class.getName() + ".prefix";

  public static final String BLOB = "BLOB";

  public static final String MANIFEST = "MANIFEST";

  public static final String TAG = "TAG";

  private static final int MAX_PATH = 1024;

  private static final String COMPONENT = "[a-z0-9]+(?:(?:\\.|_|__|-+)[a-z0-9]+)*";

  private static final String NAME = "(" + COMPONENT + "(?:/" + COMPONENT + ")*)";

  static final String TAG_REGEX = "[A-Za-z0-9_][A-Za-z0-9._-]{0,127}";

  static final String DIGEST_REGEX = "sha256:[a-f0-9]{64}";

  private static final Pattern DIGEST = Pattern.compile(DIGEST_REGEX);

  private static final Pattern NAME_ONLY = Pattern.compile(NAME);

  private static final String UUID = "([a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12})";

  private static final Pattern PING = Pattern.compile("/v2/?");

  private static final Pattern CATALOG = Pattern.compile("/v2/_catalog");

  private static final Pattern MANIFESTS =
      Pattern.compile("/v2/" + NAME + "/manifests/(" + TAG_REGEX + "|" + DIGEST_REGEX + ")");

  private static final Pattern BLOBS = Pattern.compile("/v2/" + NAME + "/blobs/(" + DIGEST_REGEX + ")");

  private static final Pattern UPLOAD_START = Pattern.compile("/v2/" + NAME + "/blobs/uploads/?");

  private static final Pattern UPLOAD = Pattern.compile("/v2/" + NAME + "/blobs/uploads/" + UUID);

  private static final Pattern TAGS = Pattern.compile("/v2/" + NAME + "/tags/list");

  private static final Pattern REFERRERS = Pattern.compile("/v2/" + NAME + "/referrers/(" + DIGEST_REGEX + ")");

  public enum Kind
  {
    PING, CATALOG, MANIFEST, BLOB, UPLOAD_START, UPLOAD, TAGS, REFERRERS
  }

  /**
   * A parsed registry path; {@code reference} is a tag or digest for manifests, a digest for blobs and referrers,
   * and an upload id for uploads.
   */
  public record DockerPath(Kind kind, @Nullable String name, @Nullable String reference)
  {
    public boolean isDigest() {
      return reference != null && DockerPaths.isDigest(reference);
    }
  }

  private DockerPaths() {
  }

  /**
   * Returns the parsed path, or {@code null} when it is not a valid registry path.
   */
  @Nullable
  public static DockerPath parse(final String path) {
    if (path == null || path.length() > MAX_PATH) {
      return null;
    }
    if (PING.matcher(path).matches()) {
      return new DockerPath(Kind.PING, null, null);
    }
    if (CATALOG.matcher(path).matches()) {
      return new DockerPath(Kind.CATALOG, null, null);
    }
    DockerPath parsed = match(MANIFESTS, Kind.MANIFEST, path);
    parsed = parsed != null ? parsed : match(BLOBS, Kind.BLOB, path);
    parsed = parsed != null ? parsed : match(UPLOAD, Kind.UPLOAD, path);
    parsed = parsed != null ? parsed : match(REFERRERS, Kind.REFERRERS, path);
    if (parsed != null) {
      return parsed;
    }
    Matcher matcher = UPLOAD_START.matcher(path);
    if (matcher.matches()) {
      return new DockerPath(Kind.UPLOAD_START, matcher.group(1), null);
    }
    matcher = TAGS.matcher(path);
    if (matcher.matches()) {
      return new DockerPath(Kind.TAGS, matcher.group(1), null);
    }
    return null;
  }

  @Nullable
  private static DockerPath match(final Pattern pattern, final Kind kind, final String path) {
    Matcher matcher = pattern.matcher(path);
    return matcher.matches() ? new DockerPath(kind, matcher.group(1), matcher.group(2)) : null;
  }

  public static boolean isDigest(final String reference) {
    return DIGEST.matcher(reference).matches();
  }

  public static boolean isName(final String name) {
    return name != null && name.length() <= MAX_PATH && NAME_ONLY.matcher(name).matches();
  }

  public static String blobPath(final String digest) {
    return "/v2/-/blobs/" + digest;
  }

  public static String manifestPath(final String name, final String reference) {
    return "/v2/" + name + "/manifests/" + reference;
  }
}
