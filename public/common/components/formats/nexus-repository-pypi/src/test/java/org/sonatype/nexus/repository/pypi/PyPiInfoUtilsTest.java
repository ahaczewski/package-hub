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
package org.sonatype.nexus.repository.pypi;

import java.io.InputStream;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.anEmptyMap;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.startsWith;

public class PyPiInfoUtilsTest
{
  private static final String CLASSIFIERS = String.join("\n",
      "Development Status :: 3 - Alpha",
      "Intended Audience :: Developers",
      "Topic :: Software Development :: Build Tools",
      "License :: OSI Approved :: MIT License",
      "Programming Language :: Python :: 2",
      "Programming Language :: Python :: 2.6",
      "Programming Language :: Python :: 2.7",
      "Programming Language :: Python :: 3",
      "Programming Language :: Python :: 3.3",
      "Programming Language :: Python :: 3.4",
      "Programming Language :: Python :: 3.5");

  @Test
  public void extractsMetadataFromEveryArchiveType() throws Exception {
    Map<String, String> archiveTypes = Map.of(
        "sample-1.2.0.tar.bz2", "tar.bzip2",
        "sample-1.2.0.tar.gz", "tar.gz",
        "sample-1.2.0.zip", "zip",
        "sample-1.2.0.tar.Z", "tar.z",
        "sample-1.2.0-py2.7.egg", "zip",
        "sample-1.2.0-py2.py3-none-any.whl", "zip");

    for (Map.Entry<String, String> entry : archiveTypes.entrySet()) {
      Map<String, String> metadata = extract(entry.getKey());
      assertThat(entry.getKey(), metadata.get("name"), equalTo("sample"));
      assertThat(entry.getKey(), metadata.get("version"), equalTo("1.2.0"));
      assertThat(entry.getKey(), metadata.get("summary"), equalTo("A sample Python project"));
      assertThat(entry.getKey(), metadata.get("keywords"), equalTo("sample setuptools development"));
      assertThat(entry.getKey(), metadata.get("classifiers"), equalTo(CLASSIFIERS));
      assertThat(entry.getKey(), metadata.get("description"), startsWith("A sample Python project\n=="));
      assertThat(entry.getKey(), metadata.get("archive_type"), equalTo(entry.getValue()));
    }
  }

  @Test
  public void extractsWheelOnlyMetadata() throws Exception {
    Map<String, String> metadata = extract("sample-1.2.0-py2.py3-none-any.whl");
    assertThat(metadata.get("metadata_version"), equalTo("2.0"));
    assertThat(metadata.get("provides_extra"), equalTo("dev\ntest"));
    assertThat(metadata.get("requires_dist"),
        equalTo("peppercorn\ncheck-manifest; extra == 'dev'\ncoverage; extra == 'test'"));
  }

  @Test
  public void returnsNoMetadataForNonArchives() throws Exception {
    assertThat(extract("sample-index.html"), anEmptyMap());
  }

  @Test
  public void parsesNonAsciiHeaderValues() throws Exception {
    try (InputStream in = resource("sample-metadata.txt")) {
      Map<String, List<String>> attributes = PyPiInfoUtils.parsePackageInfo(in);
      assertThat(attributes, equalTo(Map.of(
          "entrya", List.of("Miguel Ángel García"),
          "entryb", List.of("随机字符"),
          "entryc", List.of("I'm just some normal, boring text!"),
          "entryd", List.of("slumpmässiga tecken"),
          "entrye", List.of("caràcters aleatoris"),
          "entryf", List.of("أحرف عشوائية"),
          "entryg", List.of("بے ترتیب حروف"),
          "entryh", List.of("यादृच्छिक वर्ण"),
          "entryi", List.of("случайные символы"))));
    }
  }

  @Test
  public void readsAtMostTheMetadataLimitFromAnEndlessBody() throws Exception {
    byte[] line = "x".repeat(1023).concat("\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);
    InputStream endless = new InputStream()
    {
      private long position;

      @Override
      public int read() {
        return line[(int) (position++ % line.length)];
      }
    };
    InputStream metadata = new java.io.SequenceInputStream(
        new java.io.ByteArrayInputStream("Name: big\nVersion: 1.0\n\n".getBytes(java.nio.charset.StandardCharsets.UTF_8)),
        endless);

    Map<String, List<String>> attributes = PyPiInfoUtils.parsePackageInfo(metadata);

    assertThat(attributes.get("name"), equalTo(List.of("big")));
    assertThat((long) attributes.get("description").get(0).length() <= PyPiInfoUtils.MAX_METADATA_SIZE,
        equalTo(true));
  }

  @Test
  public void trimsSpacesAroundNewlinesLikeTheOriginalExpression() {
    for (String text : List.of("", " ", "a", "  a  ", "a \n b", "a  \n\n  b", "\n", "  \n  ", "a\n  ", "x  y \n z  ")) {
      assertThat("[" + text + "]", PyPiInfoUtils.trimSpacesAroundNewlines(text),
          equalTo(text.replaceAll("[ ]*\\n[ ]*", "\n")));
    }
  }

  @Test(timeout = 2000)
  public void normalizesPathologicalMetadataInLinearTime() throws Exception {
    String spaces = " ".repeat((int) PyPiInfoUtils.MAX_METADATA_SIZE);
    String metadata = "Name: evil\nVersion: 1.0\nSummary: x" + spaces + "y\n\n" + spaces + "z";

    Map<String, List<String>> attributes = PyPiInfoUtils.parsePackageInfo(
        new java.io.ByteArrayInputStream(metadata.getBytes(java.nio.charset.StandardCharsets.UTF_8)));

    assertThat(attributes.get("name"), equalTo(List.of("evil")));
  }

  private static Map<String, String> extract(final String name) throws Exception {
    try (InputStream in = resource(name)) {
      return PyPiInfoUtils.extractMetadata(in);
    }
  }

  private static InputStream resource(final String name) {
    return PyPiInfoUtilsTest.class.getResourceAsStream("internal/" + name);
  }
}
