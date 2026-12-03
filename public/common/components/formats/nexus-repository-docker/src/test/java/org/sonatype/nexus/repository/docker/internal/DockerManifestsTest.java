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

import java.util.List;

import org.sonatype.nexus.repository.docker.internal.DockerManifests.InvalidManifestException;
import org.sonatype.nexus.repository.docker.internal.DockerManifests.Manifest;

import org.junit.Test;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.Assert.assertThrows;
import static org.sonatype.nexus.repository.docker.internal.DockerManifests.DOCKER_MANIFEST;
import static org.sonatype.nexus.repository.docker.internal.DockerManifests.OCI_INDEX;
import static org.sonatype.nexus.repository.docker.internal.DockerManifests.OCI_MANIFEST;

public class DockerManifestsTest
{
  private static final String A = "sha256:" + "a".repeat(64);

  private static final String B = "sha256:" + "b".repeat(64);

  private static final String C = "sha256:" + "c".repeat(64);

  @Test
  public void imageManifestReferencesConfigAndLayersButNotForeignLayers() throws Exception {
    Manifest manifest = parse("""
        {"schemaVersion":2,"mediaType":"%s",
         "config":{"mediaType":"application/vnd.docker.container.image.v1+json","digest":"%s","size":1},
         "layers":[{"digest":"%s","size":2},{"digest":"%s","size":3,"urls":["https://example.com/l"]}]}
        """.formatted(DOCKER_MANIFEST, A, B, C), null);

    assertThat(manifest.mediaType(), is(DOCKER_MANIFEST));
    assertThat(manifest.blobs(), is(List.of(A, B)));
    assertThat(manifest.manifests(), empty());
    assertThat(manifest.subject(), nullValue());
    assertThat(manifest.artifactType(), is("application/vnd.docker.container.image.v1+json"));
  }

  @Test
  public void indexReferencesChildManifests() throws Exception {
    Manifest manifest = parse("""
        {"schemaVersion":2,"manifests":[{"digest":"%s"},{"digest":"%s"}]}
        """.formatted(A, B), OCI_INDEX + "; charset=utf-8");

    assertThat(manifest.mediaType(), is(OCI_INDEX));
    assertThat(manifest.manifests(), is(List.of(A, B)));
    assertThat(manifest.blobs(), empty());
  }

  @Test
  public void ociArtifactWithSubjectAndNoMediaTypeInBody() throws Exception {
    Manifest manifest = parse("""
        {"schemaVersion":2,"artifactType":"application/vnd.example.sbom",
         "config":{"mediaType":"application/vnd.oci.empty.v1+json","digest":"%s","size":2},
         "layers":[],"subject":{"mediaType":"%s","digest":"%s","size":9}}
        """.formatted(A, OCI_MANIFEST, B), OCI_MANIFEST);

    assertThat(manifest.mediaType(), is(OCI_MANIFEST));
    assertThat(manifest.subject(), is(B));
    assertThat(manifest.artifactType(), is("application/vnd.example.sbom"));
    assertThat(manifest.blobs(), is(List.of(A)));
  }

  @Test
  public void rejectsWhatTheRegistryCannotServe() {
    for (String body : new String[]{
        "not json",
        "[]",
        "{\"schemaVersion\":1,\"fsLayers\":[]}",
        "{\"schemaVersion\":2,\"mediaType\":\"application/x-unknown\"}",
        "{\"schemaVersion\":2,\"mediaType\":\"" + OCI_INDEX + "\",\"manifests\":[{\"digest\":\"md5:abc\"}]}",
        "{\"schemaVersion\":2,\"config\":{\"digest\":\"sha256:../../x\"},\"layers\":[]}"}) {
      assertThrows(body, InvalidManifestException.class, () -> parse(body, null));
    }
  }

  @Test
  public void declaredTypeMustAgreeWithTheBody() {
    assertThrows(InvalidManifestException.class, () -> parse(
        "{\"schemaVersion\":2,\"mediaType\":\"" + OCI_INDEX + "\",\"manifests\":[]}", DOCKER_MANIFEST));
  }

  private static Manifest parse(final String json, final String contentType) throws InvalidManifestException {
    return DockerManifests.parse(json.getBytes(UTF_8), contentType);
  }
}
