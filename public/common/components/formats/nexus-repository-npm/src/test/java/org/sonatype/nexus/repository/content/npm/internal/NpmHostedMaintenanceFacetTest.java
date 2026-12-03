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

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.sonatype.nexus.repository.content.fluent.FluentComponent;
import org.sonatype.nexus.repository.npm.internal.NpmPackageParser;

import org.junit.jupiter.api.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

class NpmHostedMaintenanceFacetTest
{
  private final NpmHostedMaintenanceFacet underTest = spy(new NpmHostedMaintenanceFacet(new NpmPackageParser()));

  @Test
  void deletesEveryComponentOfASizedStream() {
    FluentComponent first = mock(FluentComponent.class);
    FluentComponent second = mock(FluentComponent.class);
    doReturn(Set.of("/a")).when(underTest).deleteComponent(any());

    // cleanup passes a list's stream, whose count() is known without visiting the elements
    int deleted = underTest.deleteComponents(List.of(first, second).stream());

    assertThat(deleted, is(2));
    verify(underTest).deleteComponent(first);
    verify(underTest).deleteComponent(second);
  }

  @Test
  void countsOnlyComponentsThatWereDeleted() {
    FluentComponent deleted = mock(FluentComponent.class);
    FluentComponent gone = mock(FluentComponent.class);
    doReturn(Set.of("/a")).when(underTest).deleteComponent(deleted);
    doReturn(Set.of()).when(underTest).deleteComponent(gone);

    assertThat(underTest.deleteComponents(Stream.of(deleted, gone)), is(1));
  }

  @Test
  void deletesNothingFromAnEmptyStream() {
    assertThat(underTest.deleteComponents(Stream.empty()), is(0));
    verify(underTest, never()).deleteComponent(any());
  }
}
