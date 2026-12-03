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

import java.util.Map;

import org.sonatype.nexus.repository.IllegalOperationException;
import org.sonatype.nexus.repository.view.payloads.TempBlob;

import com.google.common.hash.HashCode;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.sonatype.nexus.common.hash.HashAlgorithm.MD5;
import static org.sonatype.nexus.common.hash.HashAlgorithm.SHA256;

public class PyPiStorageUtilsTest
{
  private static final String MD5_HEX = "00c3db1c8ab5d10a2049fe384c8d53e5";

  private static final String SHA256_HEX = "70761cfe03c773ceb22aa2f671b4757976145175cdfca038c02654d061d6dcc5";

  private final TempBlob tempBlob = mock(TempBlob.class);

  @Before
  public void setup() {
    when(tempBlob.getHashes()).thenReturn(Map.of(MD5, HashCode.fromString(MD5_HEX), SHA256,
        HashCode.fromString(SHA256_HEX)));
  }

  @Test
  public void acceptsUploadsWithoutDigests() {
    PyPiStorageUtils.validateDigests(Map.of(), tempBlob);
    PyPiStorageUtils.validateDigests(Map.of("md5_digest", "", "sha256_digest", " "), tempBlob);
  }

  @Test
  public void acceptsMatchingDigestsInAnyCase() {
    PyPiStorageUtils.validateDigests(Map.of("md5_digest", MD5_HEX, "sha256_digest", SHA256_HEX.toUpperCase()),
        tempBlob);
  }

  @Test
  public void acceptsValidUploadCoordinates() {
    PyPiStorageUtils.validateUploadCoordinates("NxDemo.Pkg", "1.0.post1", "nxdemo_pkg-1.0.post1-py3-none-any.whl");
    PyPiStorageUtils.validateUploadCoordinates("a", "1", "a-1.tar.gz");
  }

  @Test
  public void rejectsUploadCoordinatesThatEscapeThePackageDirectory() {
    String[][] invalid = {
        {null, "1.0", "a-1.0.tar.gz"},
        {"", "1.0", "a-1.0.tar.gz"},
        {"../a", "1.0", "a-1.0.tar.gz"},
        {"a/b", "1.0", "a-1.0.tar.gz"},
        {"-a", "1.0", "a-1.0.tar.gz"},
        {"a", "../1.0", "a-1.0.tar.gz"},
        {"a", "1.0\\x", "a-1.0.tar.gz"},
        {"a", " ", "a-1.0.tar.gz"},
        {"a", "1.0", "../../a-1.0.tar.gz"},
        {"a", "1.0", "x/a-1.0.tar.gz"},
        {"a", "1.0", "x\\a-1.0.tar.gz"},
        {"a", "1.0", null}};
    for (String[] coordinates : invalid) {
      assertThrows(String.join("|", java.util.Arrays.asList(coordinates)), IllegalOperationException.class,
          () -> PyPiStorageUtils.validateUploadCoordinates(coordinates[0], coordinates[1], coordinates[2]));
    }
  }

  @Test
  public void rejectsAnyMismatchingDigest() {
    assertThrows(IllegalOperationException.class,
        () -> PyPiStorageUtils.validateDigests(Map.of("md5_digest", "ffff"), tempBlob));
    assertThrows(IllegalOperationException.class,
        () -> PyPiStorageUtils.validateDigests(Map.of("md5_digest", MD5_HEX, "sha256_digest", "ffff"), tempBlob));
  }
}
