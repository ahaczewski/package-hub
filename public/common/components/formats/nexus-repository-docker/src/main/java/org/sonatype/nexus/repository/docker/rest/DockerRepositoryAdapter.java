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
package org.sonatype.nexus.repository.docker.rest;

import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.docker.DockerFormat;
import org.sonatype.nexus.repository.rest.api.SimpleApiRepositoryAdapter;
import org.sonatype.nexus.repository.rest.api.model.AbstractApiRepository;
import org.sonatype.nexus.repository.rest.api.model.DockerHostedStorageAttributes;
import org.sonatype.nexus.repository.rest.api.model.HostedStorageAttributes;
import org.sonatype.nexus.repository.routing.RoutingRuleStore;
import org.sonatype.nexus.repository.types.GroupType;
import org.sonatype.nexus.repository.types.HostedType;
import org.sonatype.nexus.repository.types.ProxyType;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

@Component
@Qualifier(DockerFormat.NAME)
public class DockerRepositoryAdapter
    extends SimpleApiRepositoryAdapter
{
  @Autowired
  public DockerRepositoryAdapter(final RoutingRuleStore routingRuleStore) {
    super(routingRuleStore);
  }

  @Override
  public AbstractApiRepository adapt(final Repository repository) {
    DockerAttributes docker = DockerAttributes.read(repository.getConfiguration().attributes("docker"));
    return switch (repository.getType().toString()) {
      case HostedType.NAME -> new DockerApiRepositories.Hosted(
          repository.getName(),
          repository.getUrl(),
          repository.getConfiguration().isOnline(),
          dockerStorage(repository),
          getCleanupPolicyAttributes(repository),
          getComponentAttributes(repository),
          docker);
      case ProxyType.NAME -> new DockerApiRepositories.Proxy(
          repository.getName(),
          repository.getUrl(),
          repository.getConfiguration().isOnline(),
          getStorageAttributes(repository),
          getCleanupPolicyAttributes(repository),
          getProxyAttributes(repository),
          getNegativeCacheAttributes(repository),
          getHttpClientAttributes(repository),
          getRoutingRuleName(repository),
          getReplicationAttributes(repository),
          docker,
          DockerProxyAttributes.read(repository.getConfiguration().attributes("dockerProxy")));
      case GroupType.NAME -> new DockerApiRepositories.Group(
          repository.getName(),
          repository.getUrl(),
          repository.getConfiguration().isOnline(),
          getStorageAttributes(repository),
          getGroupAttributes(repository),
          docker);
      default -> throw new IllegalArgumentException("Unsupported repository type: " + repository.getType());
    };
  }

  private DockerHostedStorageAttributes dockerStorage(final Repository repository) {
    HostedStorageAttributes storage = getHostedStorageAttributes(repository);
    Object latestPolicy = repository.getConfiguration().attributes("storage").get("latestPolicy");
    return new DockerHostedStorageAttributes(storage.getBlobStoreName(), storage.getStrictContentTypeValidation(),
        null, storage.getWritePolicy(), latestPolicy != null && Boolean.parseBoolean(latestPolicy.toString()));
  }
}
