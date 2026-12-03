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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.sonatype.nexus.mime.internal.DefaultMimeSupport;
import org.sonatype.nexus.repository.InvalidContentException;
import org.sonatype.nexus.repository.mime.DefaultContentValidator;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.compressors.lzma.LZMACompressorOutputStream;
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream;
import org.junit.jupiter.api.Test;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;

/**
 * Every file the format stores, uploaded or proxied, must pass strict content type validation.
 */
class PyPiContentTypesTest
{
  private static final String SIGNATURE = """
      -----BEGIN PGP SIGNATURE-----

      iHUEABYKAB0WIQRHnUrW3hLbd5pFHE2zZzxbPZQ1UwUCZ0B6TAAKCRCzZzxbPZQ1
      U2JZAQCxw2C3XkT3Y3y5fOq3J1C9kqVtq6dXjQ3dJr4w4wQkFwEA0n8lKxk3m2Qn
      2b9s3oSgR1rJ6m9mN3L2r1vWZ5qQ4gA=
      =abcd
      -----END PGP SIGNATURE-----
      """;

  private static final String METADATA = """
      Metadata-Version: 2.1
      Name: sample
      Version: 1.2.0
      Summary: A sample Python project
      Requires-Python: >=3.8
      Requires-Dist: requests>=2

      A longer description.
      """;

  private static final String PROJECT_PAGE = """
      <!DOCTYPE html>
      <html>
        <head><meta name="pypi:repository-version" content="1.1"><title>Links for sample</title></head>
        <body>
          <h1>Links for sample</h1>
          <a href="../../packages/sample/1.2.0/sample-1.2.0.tar.gz#sha256=00" data-requires-python="&gt;=3.8">sample-1.2.0.tar.gz</a><br/>
        </body>
      </html>
      """;

  private final PyPiContentValidator underTest =
      new PyPiContentValidator(new DefaultContentValidator(new DefaultMimeSupport()));

  @Test
  void strictValidationAcceptsEveryFileTheFormatStores() throws Exception {
    Map<String, byte[]> files = new LinkedHashMap<>();
    byte[] tar = tar();
    files.put("sample-1.2.0.tar.gz", resource("sample-1.2.0.tar.gz"));
    files.put("sample-1.2.0.tgz", resource("sample-1.2.0.tar.gz"));
    files.put("sample-1.2.0.tar.bz2", resource("sample-1.2.0.tar.bz2"));
    files.put("sample-1.2.0.tbz", resource("sample-1.2.0.tar.bz2"));
    files.put("sample-1.2.0.tar.Z", resource("sample-1.2.0.tar.Z"));
    files.put("sample-1.2.0.tz", resource("sample-1.2.0.tar.Z"));
    files.put("sample-1.2.0.taz", resource("sample-1.2.0.tar.Z"));
    files.put("sample-1.2.0.zip", resource("sample-1.2.0.zip"));
    files.put("sample-1.2.0-py2.py3-none-any.whl", resource("sample-1.2.0-py2.py3-none-any.whl"));
    files.put("sample-1.2.0-py2.7.egg", resource("sample-1.2.0-py2.7.egg"));
    files.put("sample-1.2.0.tar", tar);
    files.put("sample-1.2.0.tar.xz", compress(tar, XZCompressorOutputStream::new));
    files.put("sample-1.2.0.txz", compress(tar, XZCompressorOutputStream::new));
    files.put("sample-1.2.0.tar.lzma", compress(tar, LZMACompressorOutputStream::new));
    files.put("sample-1.2.0.tar.lz", compress(tar, LZMACompressorOutputStream::new));
    files.put("sample-1.2.0.tlz", compress(tar, LZMACompressorOutputStream::new));
    files.put("sample-1.2.0-py3-none-any.whl.metadata", METADATA.getBytes(UTF_8));
    files.put("sample-1.2.0.tar.gz.asc", SIGNATURE.getBytes(UTF_8));
    files.put("sample-1.2.0-py3-none-any.whl.asc", SIGNATURE.getBytes(UTF_8));

    List<String> rejected = new ArrayList<>();
    for (Map.Entry<String, byte[]> file : files.entrySet()) {
      check(rejected, "/packages/sample/1.2.0/" + file.getKey(), file.getValue());
    }
    check(rejected, "/simple/sample/", PROJECT_PAGE.getBytes(UTF_8));
    check(rejected, "/simple/", PROJECT_PAGE.getBytes(UTF_8));

    assertThat(rejected, empty());
  }

  private void check(final List<String> rejected, final String path, final byte[] content) throws IOException {
    // uploads declare octet-stream; proxies pass on what the upstream declared, which varies
    for (String declared : new String[]{"application/octet-stream", "binary/octet-stream", "text/html", null}) {
      try {
        underTest.determineContentType(true, () -> new ByteArrayInputStream(content), null, path, declared);
      }
      catch (InvalidContentException e) {
        rejected.add(path + " (" + declared + "): " + e.getMessage());
      }
    }
  }

  private static byte[] resource(final String name) throws IOException {
    try (InputStream in = PyPiContentTypesTest.class.getResourceAsStream(name)) {
      return in.readAllBytes();
    }
  }

  private static byte[] tar() throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (TarArchiveOutputStream tar = new TarArchiveOutputStream(bytes)) {
      byte[] content = METADATA.getBytes(UTF_8);
      TarArchiveEntry entry = new TarArchiveEntry("sample-1.2.0/PKG-INFO");
      entry.setSize(content.length);
      tar.putArchiveEntry(entry);
      tar.write(content);
      tar.closeArchiveEntry();
    }
    return bytes.toByteArray();
  }

  private static byte[] compress(final byte[] content, final Compressor compressor) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (OutputStream out = compressor.wrap(bytes)) {
      out.write(content);
    }
    return bytes.toByteArray();
  }

  private interface Compressor
  {
    OutputStream wrap(OutputStream out) throws IOException;
  }
}
