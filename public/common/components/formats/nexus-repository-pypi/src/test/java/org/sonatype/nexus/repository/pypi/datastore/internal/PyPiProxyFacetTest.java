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
package org.sonatype.nexus.repository.pypi.datastore.internal;

import java.net.URI;
import java.util.Map;
import java.util.Optional;

import org.sonatype.nexus.common.collect.AttributesMap;
import org.sonatype.nexus.common.template.TemplateHelper;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.content.fluent.FluentAsset;
import org.sonatype.nexus.repository.pypi.AssetKind;
import org.sonatype.nexus.repository.pypi.datastore.PypiContentFacet;
import org.sonatype.nexus.repository.view.Content;
import org.sonatype.nexus.repository.view.Context;
import org.sonatype.nexus.repository.view.Request;
import org.sonatype.nexus.repository.view.matchers.token.TokenMatcher;
import org.sonatype.nexus.repository.view.payloads.StringPayload;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

class PyPiProxyFacetTest
{
  private static final String PROJECT_PAGE = """
      <html><body>
      <a href="https://files.pythonhosted.org/packages/ab/cd/requests-2.0-py3-none-any.whl#sha256=12"
         data-core-metadata="sha256=34">requests-2.0-py3-none-any.whl</a>
      <a href="../../packages/ef/requests-2.0.tar.gz#md5=56">requests-2.0.tar.gz</a>
      </body></html>""";

  private final PypiContentFacet content = mock(PypiContentFacet.class);

  private PyPiProxyFacet underTest;

  @BeforeEach
  void setUp() throws Exception {
    Repository repository = mock(Repository.class);
    when(repository.facet(PypiContentFacet.class)).thenReturn(content);
    when(content.getAsset(anyString())).thenReturn(Optional.empty());
    FluentAsset page = mock(FluentAsset.class);
    when(page.download()).thenAnswer(i -> new Content(new StringPayload(PROJECT_PAGE, "text/html")));
    when(content.getAsset("/simple/requests/")).thenReturn(Optional.of(page));

    underTest = spy(new PyPiProxyFacet(mock(TemplateHelper.class)));
    underTest.attach(repository);
    doReturn(URI.create("https://pypi.org")).when(underTest).getRemoteUrl();
  }

  @Test
  void projectPagesAreFetchedFromTheNormalizedSlashedUpstreamUrl() {
    assertThat(underTest.getUrl(context(AssetKind.INDEX, "/simple/Requests", "Requests")),
        equalTo("simple/requests/"));
    assertThat(underTest.getUrl(context(AssetKind.INDEX, "/simple/Zope.Interface/", "Zope.Interface")),
        equalTo("simple/zope-interface/"));
    assertThat(underTest.getUrl(context(AssetKind.ROOT_INDEX, "/simple/", null)), equalTo("simple/"));
  }

  @Test
  void filesResolveThroughTheCachedProjectPage() {
    assertThat(packageUrl("/packages/Requests/2.0/requests-2.0-py3-none-any.whl"),
        equalTo("https://files.pythonhosted.org/packages/ab/cd/requests-2.0-py3-none-any.whl"));
    assertThat(packageUrl("/packages/requests/2.0/requests-2.0.tar.gz"),
        equalTo("https://pypi.org/packages/ef/requests-2.0.tar.gz"));
  }

  @Test
  void sidecarsResolveNextToTheirDistribution() {
    assertThat(packageUrl("/packages/requests/2.0/requests-2.0-py3-none-any.whl.metadata"),
        equalTo("https://files.pythonhosted.org/packages/ab/cd/requests-2.0-py3-none-any.whl.metadata"));
    assertThat(packageUrl("/packages/requests/2.0/requests-2.0.tar.gz.asc"),
        equalTo("https://pypi.org/packages/ef/requests-2.0.tar.gz.asc"));
  }

  private String packageUrl(final String path) {
    return underTest.getUrl(context(AssetKind.PACKAGE, path, null));
  }

  private static Context context(final AssetKind assetKind, final String path, final String name) {
    Context context = mock(Context.class);
    Request request = mock(Request.class);
    when(request.getPath()).thenReturn(path);
    when(context.getRequest()).thenReturn(request);
    AttributesMap attributes = new AttributesMap();
    attributes.set(AssetKind.class, assetKind);
    TokenMatcher.State state = mock(TokenMatcher.State.class);
    when(state.getTokens()).thenReturn(name == null ? Map.of("path", path) : Map.of("name", name));
    attributes.set(TokenMatcher.State.class, state);
    when(context.getAttributes()).thenReturn(attributes);
    return context;
  }
}
