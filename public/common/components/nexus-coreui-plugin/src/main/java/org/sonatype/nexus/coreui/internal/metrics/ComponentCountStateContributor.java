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

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.sonatype.nexus.rapture.StateContributor;
import org.sonatype.nexus.repository.content.facet.ContentFacet;
import org.sonatype.nexus.repository.manager.RepositoryManager;

import com.google.common.base.Suppliers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;
import static java.util.stream.StreamSupport.stream;

/**
 * Publishes the number of components in all repositories, which the dashboard shows.
 */
@Component
public class ComponentCountStateContributor
    implements StateContributor
{
  private final Logger log = LoggerFactory.getLogger(getClass());

  private final RepositoryManager repositoryManager;

  // counting can take seconds on a large server, and every open browser tab polls the state
  private final Supplier<CompletableFuture<Void>> refresh =
      Suppliers.memoizeWithExpiration(this::startCounting, 1, TimeUnit.MINUTES);

  private CompletableFuture<Void> counting = CompletableFuture.completedFuture(null);

  private volatile Map<String, Object> state = Map.of();

  @Autowired
  public ComponentCountStateContributor(final RepositoryManager repositoryManager) {
    this.repositoryManager = requireNonNull(repositoryManager);
  }

  @Override
  public Map<String, Object> getState() {
    refresh.get();
    return state;
  }

  private CompletableFuture<Void> startCounting() {
    if (counting.isDone()) {
      counting = CompletableFuture.runAsync(this::count);
    }
    return counting;
  }

  private void count() {
    try {
      long count = stream(repositoryManager.browse().spliterator(), false)
          .flatMap(repository -> repository.optionalFacet(ContentFacet.class).stream())
          .mapToLong(content -> content.components().count())
          .sum();
      state = Map.of("contentUsageEvaluationResult",
          List.of(Map.of("metricName", "component_total_count", "metricValue", count)));
    }
    catch (Exception e) {
      log.warn("Could not count components", e);
    }
  }
}
