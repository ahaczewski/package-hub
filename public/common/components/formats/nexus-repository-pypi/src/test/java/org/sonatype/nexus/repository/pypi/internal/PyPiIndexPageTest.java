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

import java.util.List;
import java.util.Map;

import org.sonatype.nexus.common.app.ApplicationVersionSupport;
import org.sonatype.nexus.common.app.BaseUrlHolder;
import org.sonatype.nexus.common.template.TemplateHelper;
import org.sonatype.nexus.internal.template.TemplateHelperImpl;
import org.sonatype.nexus.internal.template.VelocityEngineProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.mock;

/**
 * Renders project and root pages and reads them back the way an installer would.
 */
public class PyPiIndexPageTest
{
  private TemplateHelper templateHelper;

  @Before
  public void setup() throws Exception {
    BaseUrlHolder.set("http://localhost:8081", "/");
    templateHelper = new TemplateHelperImpl(mock(ApplicationVersionSupport.class),
        new VelocityEngineProvider(20).getObject(), false);
  }

  @After
  public void cleanup() {
    BaseUrlHolder.unset();
  }

  @Test
  public void projectPageRoundTripsLinksAndAttributes() {
    List<PyPiLink> links = List.of(
        new PyPiLink("sample-1.0-py3-none-any.whl", "../../packages/sample/1.0/sample-1.0-py3-none-any.whl#sha256=ab",
            Map.of("data-requires-python", ">=3.8", "data-core-metadata", "sha256=cd", "data-yanked", "")),
        new PyPiLink("sample-1.0.tar.gz", "../../packages/sample/1.0/sample-1.0.tar.gz#md5=ef"));

    String html = PyPiIndexUtils.buildIndexPage(templateHelper, "sample", links);

    assertThat(html, containsString("<meta name=\"pypi:repository-version\" content=\"1.0\">"));
    assertThat(html, containsString("data-requires-python=\"&gt;=3.8\""));
    assertThat(PyPiIndexUtils.extractLinksFromIndex(html), equalTo(links));
  }

  @Test
  public void projectPageEscapesUpstreamContent() {
    String html = PyPiIndexUtils.buildIndexPage(templateHelper, "<script>x</script>", List.of(
        new PyPiLink("a\"><script>alert(1)</script>", "\" onclick=\"alert(1)",
            Map.of("data-x\" onload=\"y", "\"><script>"))));

    assertThat(html, not(containsString("<script>")));
    assertThat(html, not(containsString("\" onclick")));
    assertThat(html, not(containsString("\" onload")));
  }

  @Test
  public void rootPageListsEveryProject() {
    List<PyPiLink> links = List.of(new PyPiLink("one", "one/"), new PyPiLink("two", "two/"));

    String html = PyPiIndexUtils.buildRootIndexPage(templateHelper, links);

    assertThat(PyPiIndexUtils.extractLinksFromIndex(html), equalTo(links));
  }

  @Test
  public void emptyPagesHaveNoLinks() {
    assertThat(PyPiIndexUtils.extractLinksFromIndex(PyPiIndexUtils.buildIndexPage(templateHelper, "x", List.of())),
        equalTo(List.of()));
    assertThat(PyPiIndexUtils.extractLinksFromIndex(PyPiIndexUtils.buildRootIndexPage(templateHelper, List.of())),
        equalTo(List.of()));
  }
}
