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
package org.sonatype.nexus.repository.content.npm.internal;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.sonatype.nexus.common.collect.AttributesMap;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.Type;
import org.sonatype.nexus.repository.group.GroupHandler.DispatchedRepositories;
import org.sonatype.nexus.repository.http.HttpResponses;
import org.sonatype.nexus.repository.types.HostedType;
import org.sonatype.nexus.repository.types.ProxyType;
import org.sonatype.nexus.repository.view.Content;
import org.sonatype.nexus.repository.view.Context;
import org.sonatype.nexus.repository.view.Response;
import org.sonatype.nexus.repository.view.matchers.token.TokenMatcher;
import org.sonatype.nexus.repository.view.payloads.StringPayload;

import org.joda.time.DateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NpmGroupPackageHandlerTest
{
  private final NpmGroupFacet groupFacet = mock(NpmGroupFacet.class);

  private final Context context = mock(Context.class);

  private final Repository hosted = member(new HostedType());

  private final Repository proxy = member(new ProxyType());

  private final LinkedHashMap<Repository, Response> responses = new LinkedHashMap<>();

  private final NpmGroupPackageHandler underTest = new NpmGroupPackageHandler()
  {
    @Override
    protected LinkedHashMap<Repository, Response> getAll(
        final Context context,
        final Iterable<Repository> members,
        final DispatchedRepositories dispatched)
    {
      return responses;
    }
  };

  @BeforeEach
  void setUp() throws Exception {
    TokenMatcher.State state = mock(TokenMatcher.State.class);
    when(state.getTokens()).thenReturn(Map.of("packageName", "pkg"));
    AttributesMap attributes = new AttributesMap();
    attributes.set(TokenMatcher.State.class, state);
    when(context.getAttributes()).thenReturn(attributes);
    Repository group = mock(Repository.class);
    when(group.facet(NpmGroupFacet.class)).thenReturn(groupFacet);
    when(context.getRepository()).thenReturn(group);
    when(groupFacet.members()).thenReturn(List.of(hosted, proxy));
    when(groupFacet.startMerge()).thenReturn(new NpmGroupFacet.MergeStart(0, DateTime.now(), "token", true));
    when(groupFacet.buildPackageRoot(any(), any(), any())).thenReturn(packageRoot());
  }

  @Test
  void aHostedMemberWithoutThePackageStillLetsTheMergeBeCached() throws Exception {
    respond(HttpResponses.notFound(), HttpResponses.ok(packageRoot()));

    assertThat(mergeCached(), is(true));
  }

  @Test
  void aProxyThatCouldNotAnswerKeepsThePartialMergeOutOfTheCache() throws Exception {
    respond(HttpResponses.ok(packageRoot()), HttpResponses.serviceUnavailable());

    assertThat(mergeCached(), is(false));
  }

  @Test
  void aHostedMemberThatCouldNotAnswerIsNotLeftOutOfTheMerge() throws Exception {
    respond(HttpResponses.serviceUnavailable(), HttpResponses.ok(packageRoot()));

    assertThat(underTest.doGet(context, new DispatchedRepositories()).getStatus().getCode(), is(503));
  }

  private void respond(final Response fromHosted, final Response fromProxy) {
    responses.put(hosted, fromHosted);
    responses.put(proxy, fromProxy);
  }

  private boolean mergeCached() throws Exception {
    underTest.doGet(context, new DispatchedRepositories());
    ArgumentCaptor<NpmGroupFacet.MergeStart> merge = ArgumentCaptor.forClass(NpmGroupFacet.MergeStart.class);
    verify(groupFacet).buildPackageRoot(any(), any(), merge.capture());
    return merge.getValue().cache();
  }

  private static Content packageRoot() {
    return new Content(new StringPayload("{\"name\":\"pkg\"}", "application/json"));
  }

  private static Repository member(final Type type) {
    Repository repository = mock(Repository.class);
    when(repository.getType()).thenReturn(type);
    return repository;
  }
}
