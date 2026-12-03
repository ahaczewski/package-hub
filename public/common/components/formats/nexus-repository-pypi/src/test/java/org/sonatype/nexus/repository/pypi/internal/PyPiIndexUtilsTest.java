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

import java.io.InputStream;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.is;

public class PyPiIndexUtilsTest
{
  @Test
  public void extractsLinksOfAProjectPage() throws Exception {
    assertThat(extract("sample-index.html"), equalTo(List.of(
        new PyPiLink("sample-1.2.0.tar.bz2", "/packages/sample-1.2.0.tar.bz2#md5=00c3db1c8ab5d10a2049fe384c8d53e5"),
        new PyPiLink("sample-1.2.1-py2.py3-none-any.whl",
            "/packages/sample-1.2.1-py2.py3-none-any.whl#md5=5c286195d47014fa0ba6e4e5b0801faf"),
        new PyPiLink("sample-1.2.1.tar.gz", "/packages/sample-1.2.1.tar.gz#md5=8c59858420df240b68e259ceae78a11d",
            Map.of("data-requires-python", ">=3.7")))));
  }

  @Test
  public void extractsNoLinksOfAnEmptyPage() throws Exception {
    assertThat(extract("sample-empty-index.html"), is(empty()));
  }

  @Test
  public void keepsEveryDataAttributeOfCurrentPyPiPages() {
    String html = "<a href=\"https://files.pythonhosted.org/packages/f9/9b/abc/requests-2.32.3-py3-none-any.whl"
        + "#sha256=70761c\" data-requires-python=\"&gt;=3.8\" data-dist-info-metadata=\"sha256=4f8c\""
        + " data-core-metadata=\"sha256=4f8c\" data-yanked=\"broken\">requests-2.32.3-py3-none-any.whl</a>";

    List<PyPiLink> links = PyPiIndexUtils.makePackageLinksNexusPaths("requests",
        PyPiIndexUtils.extractLinksFromIndex(html));

    assertThat(links, equalTo(List.of(new PyPiLink("requests-2.32.3-py3-none-any.whl",
        "../../packages/requests/2.32.3/requests-2.32.3-py3-none-any.whl#sha256=70761c",
        Map.of(
            "data-requires-python", ">=3.8",
            "data-dist-info-metadata", "sha256=4f8c",
            "data-core-metadata", "sha256=4f8c",
            "data-yanked", "broken")))));
  }

  @Test
  public void rewritesProjectLinksToRepositoryPaths() {
    Map<String, String> attributes = Map.of("data-requires-python", "3.7");
    assertThat(
        PyPiIndexUtils.makePackageLinksNexusPaths("sample",
            List.of(new PyPiLink("sample-1.2.0.tar.bz2", "../../packages/sample-1.2.0.tar.bz", attributes))),
        equalTo(List.of(
            new PyPiLink("sample-1.2.0.tar.bz2", "../../packages/sample/1.2.0/sample-1.2.0.tar.bz2", attributes))));
    assertThat(
        PyPiIndexUtils.makePackageLinksNexusPaths("sample",
            List.of(new PyPiLink("sample-1.2.0.tar.bz2", "../../packages/sample-1.2.0.tar.bz2#md5=00e5"))),
        equalTo(List.of(new PyPiLink("sample-1.2.0.tar.bz2", "../../packages/sample/1.2.0/sample-1.2.0.tar.bz2#md5=00e5"))));
  }

  @Test
  public void extractsAndRelativizesRootIndexLinks() throws Exception {
    List<PyPiLink> links = extract("pypi_index.htm");
    assertThat(links, equalTo(List.of(
        new PyPiLink("1and1", "/simple/1and1/"),
        new PyPiLink("ansible-shell", "/simple/ansible-shell/"),
        new PyPiLink("roleplay", "/simple/roleplay/"),
        new PyPiLink("tibl-cli", "/simple/tibl-cli/"),
        new PyPiLink("zzhfun", "/simple/zzhfun/"))));
    assertThat(PyPiIndexUtils.makeRootIndexLinksRelative(links), equalTo(List.of(
        new PyPiLink("1and1", "1and1/"),
        new PyPiLink("ansible-shell", "ansible-shell/"),
        new PyPiLink("roleplay", "roleplay/"),
        new PyPiLink("tibl-cli", "tibl-cli/"),
        new PyPiLink("zzhfun", "zzhfun/"))));
  }

  @Test
  public void validatesThatAProjectPageListsItsFiles() {
    assertThat(PyPiIndexUtils.validateIndexLinks("jts.python",
        List.of(new PyPiLink("jts_python-1.0.tar.gz", "x"))), is(true));
    assertThat(PyPiIndexUtils.validateIndexLinks("sample", List.of(new PyPiLink("other-1.0.tar.gz", "x"))), is(false));
    assertThat(PyPiIndexUtils.validateIndexLinks("sample", List.of()), is(false));
  }

  private List<PyPiLink> extract(final String name) throws Exception {
    try (InputStream in = getClass().getResourceAsStream(name)) {
      return PyPiIndexUtils.extractLinksFromIndex(in);
    }
  }
}
