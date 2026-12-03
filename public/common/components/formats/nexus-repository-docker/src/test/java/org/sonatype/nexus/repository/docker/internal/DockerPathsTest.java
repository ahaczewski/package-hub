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

import org.sonatype.nexus.repository.docker.internal.DockerPaths.DockerPath;

import org.junit.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.Kind.BLOB;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.Kind.CATALOG;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.Kind.MANIFEST;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.Kind.PING;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.Kind.REFERRERS;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.Kind.TAGS;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.Kind.UPLOAD;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.Kind.UPLOAD_START;

public class DockerPathsTest
{
  private static final String DIGEST = "sha256:" + "a".repeat(64);

  @Test
  public void parsesEveryEndpoint() {
    assertPath("/v2/", PING, null, null);
    assertPath("/v2", PING, null, null);
    assertPath("/v2/_catalog", CATALOG, null, null);
    assertPath("/v2/alpine/manifests/3.20", MANIFEST, "alpine", "3.20");
    assertPath("/v2/library/alpine/manifests/" + DIGEST, MANIFEST, "library/alpine", DIGEST);
    assertPath("/v2/a/b/c/blobs/" + DIGEST, BLOB, "a/b/c", DIGEST);
    assertPath("/v2/app/blobs/uploads/", UPLOAD_START, "app", null);
    assertPath("/v2/app/blobs/uploads", UPLOAD_START, "app", null);
    assertPath("/v2/app/blobs/uploads/0f8fad5b-d9cb-469f-a165-70867728950e", UPLOAD, "app",
        "0f8fad5b-d9cb-469f-a165-70867728950e");
    assertPath("/v2/my-org/my_app/tags/list", TAGS, "my-org/my_app", null);
    assertPath("/v2/app/referrers/" + DIGEST, REFERRERS, "app", DIGEST);
  }

  @Test
  public void namesWithBlobsOrManifestsSegmentsStillParse() {
    assertPath("/v2/team/blobs/manifests/latest", MANIFEST, "team/blobs", "latest");
  }

  @Test
  public void rejectsPathsOutsideTheGrammar() {
    for (String path : new String[]{
        "/v2/../etc/manifests/latest",
        "/v2/app/../other/manifests/latest",
        "/v2/./app/manifests/latest",
        "/v2/App/manifests/latest",
        "/v2/app//x/manifests/latest",
        "/v2/app/manifests/.hidden",
        "/v2/app/manifests/-tag",
        "/v2/app/manifests/" + "t".repeat(129),
        "/v2/app/blobs/sha256:short",
        "/v2/app/blobs/sha512:" + "a".repeat(128),
        "/v2/app/blobs/uploads/../../etc",
        "/v2/app/blobs/uploads/not-a-uuid",
        "/v2/-/blobs/" + DIGEST,
        "/v2/app",
        "/v2/app/tags/list/extra",
        "/v2/" + "a/".repeat(600) + "manifests/latest",
        "/repository/x"}) {
      assertThat(path, DockerPaths.parse(path), nullValue());
    }
    assertThat(DockerPaths.parse(null), nullValue());
  }

  @Test
  public void recognisesDigestsAndNames() {
    assertThat(DockerPaths.isDigest(DIGEST), is(true));
    assertThat(DockerPaths.isDigest("latest"), is(false));
    assertThat(DockerPaths.isName("library/alpine"), is(true));
    assertThat(DockerPaths.isName("Library/alpine"), is(false));
    assertThat(DockerPaths.isName("a/../b"), is(false));
  }

  @Test
  public void buildsStoragePaths() {
    assertThat(DockerPaths.blobPath(DIGEST), is("/v2/-/blobs/" + DIGEST));
    assertThat(DockerPaths.manifestPath("a/b", "1.0"), is("/v2/a/b/manifests/1.0"));
  }

  private static void assertPath(final String path, final DockerPaths.Kind kind, final String name,
      final String reference)
  {
    DockerPath parsed = DockerPaths.parse(path);
    assertThat(path, parsed, is(new DockerPath(kind, name, reference)));
  }
}
