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
package org.sonatype.nexus.coreui.internal.metrics;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.content.facet.ContentFacet;
import org.sonatype.nexus.repository.manager.RepositoryManager;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ComponentCountStateContributorTest
{
  @Mock
  private RepositoryManager repositoryManager;

  @Test
  void countsComponentsOfAllRepositoriesOncePerPeriod() {
    List<Repository> repositories = List.of(repository(2), mock(Repository.class), repository(3));
    when(repositories.get(1).optionalFacet(ContentFacet.class)).thenReturn(Optional.empty());
    when(repositoryManager.browse()).thenReturn(repositories);
    ComponentCountStateContributor underTest = new ComponentCountStateContributor(repositoryManager);

    awaitState(state(5), underTest);
    verify(repositoryManager, times(1)).browse();
  }

  @Test
  void reportsZeroWithoutRepositories() {
    when(repositoryManager.browse()).thenReturn(List.of());
    ComponentCountStateContributor underTest = new ComponentCountStateContributor(repositoryManager);

    awaitState(state(0), underTest);
  }

  @Test
  void pollsNeitherFailNorRecountWhenCountingFails() {
    when(repositoryManager.browse()).thenThrow(new IllegalStateException("broken"));
    ComponentCountStateContributor underTest = new ComponentCountStateContributor(repositoryManager);

    assertEquals(Map.of(), underTest.getState());
    verify(repositoryManager, timeout(5000)).browse();
    assertEquals(Map.of(), underTest.getState());
    verify(repositoryManager, after(200).times(1)).browse();
  }

  private static void awaitState(final Map<String, Object> expected, final ComponentCountStateContributor underTest) {
    assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
      while (!expected.equals(underTest.getState())) {
        Thread.sleep(10);
      }
    });
  }

  private static Map<String, Object> state(final long count) {
    return Map.of("contentUsageEvaluationResult",
        List.of(Map.of("metricName", "component_total_count", "metricValue", count)));
  }

  private static Repository repository(final int components) {
    ContentFacet content = mock(ContentFacet.class, RETURNS_DEEP_STUBS);
    when(content.components().count()).thenReturn(components);
    Repository repository = mock(Repository.class);
    when(repository.optionalFacet(ContentFacet.class)).thenReturn(Optional.of(content));
    return repository;
  }
}
