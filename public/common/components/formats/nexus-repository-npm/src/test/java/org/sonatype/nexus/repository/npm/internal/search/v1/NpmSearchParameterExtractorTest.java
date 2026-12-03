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

import org.sonatype.nexus.repository.npm.internal.search.v1.NpmSearchParameterExtractor;
import org.sonatype.nexus.repository.view.Parameters;

import org.junit.Test;

import static org.hamcrest.Matchers.is;
import static org.hamcrest.MatcherAssert.assertThat;

public class NpmSearchParameterExtractorTest
{
  NpmSearchParameterExtractor underTest = new NpmSearchParameterExtractor();

  @Test
  public void extractTextWithoutValue() {
    Parameters parameters = new Parameters();

    String text = underTest.extractText(parameters);
    assertThat(text, is(""));
  }

  @Test
  public void extractTextWithOnlyWhitespace() {
    Parameters parameters = new Parameters();
    parameters.set("text", "    ");

    String text = underTest.extractText(parameters);
    assertThat(text, is(""));
  }

  @Test
  public void extractTextKeepsPlainTerms() {
    assertThat(extractText("foo bar"), is("foo bar"));
  }

  @Test
  public void extractTextDropsFieldQualifiers() {
    assertThat(extractText("keywords:foo author:bar maintainer:baz scope:qux"), is("foo bar baz qux"));
  }

  @Test
  public void extractTextIgnoresUnsupportedFilters() {
    assertThat(extractText("foo is:unstable not:deprecated"), is("foo"));
  }

  @Test
  public void extractTextWithOnlyFilters() {
    assertThat(extractText("not:deprecated keywords:"), is(""));
  }

  private String extractText(final String text) {
    Parameters parameters = new Parameters();
    parameters.set("text", text);
    return underTest.extractText(parameters);
  }

  @Test
  public void extractSizeWithoutValue() {
    Parameters parameters = new Parameters();

    int size = underTest.extractSize(parameters);
    assertThat(size, is(20));
  }

  @Test
  public void extractSize() {
    Parameters parameters = new Parameters();
    parameters.set("size", "50");

    int size = underTest.extractSize(parameters);
    assertThat(size, is(50));
  }

  @Test
  public void extractSizeOverLimit() {
    Parameters parameters = new Parameters();
    parameters.set("size", "500");

    int size = underTest.extractSize(parameters);
    assertThat(size, is(250));
  }

  @Test
  public void extractUnparseableSize() {
    Parameters parameters = new Parameters();
    parameters.set("size", "foo");

    int size = underTest.extractSize(parameters);
    assertThat(size, is(20));
  }

  @Test
  public void extractFromWithoutValue() {
    Parameters parameters = new Parameters();

    int from = underTest.extractFrom(parameters);
    assertThat(from, is(0));
  }

  @Test
  public void extractFrom() {
    Parameters parameters = new Parameters();
    parameters.set("from", "50");

    int from = underTest.extractFrom(parameters);
    assertThat(from, is(50));
  }

  @Test
  public void extractUnparseableFrom() {
    Parameters parameters = new Parameters();
    parameters.set("from", "foo");

    int from = underTest.extractFrom(parameters);
    assertThat(from, is(0));
  }
}
