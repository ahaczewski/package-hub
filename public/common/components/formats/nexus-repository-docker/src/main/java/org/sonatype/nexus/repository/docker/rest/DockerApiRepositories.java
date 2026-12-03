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

import org.sonatype.nexus.repository.docker.DockerFormat;
import org.sonatype.nexus.repository.rest.api.model.CleanupPolicyAttributes;
import org.sonatype.nexus.repository.rest.api.model.ComponentAttributes;
import org.sonatype.nexus.repository.rest.api.model.DockerHostedStorageAttributes;
import org.sonatype.nexus.repository.rest.api.model.GroupAttributes;
import org.sonatype.nexus.repository.rest.api.model.HttpClientAttributes;
import org.sonatype.nexus.repository.rest.api.model.NegativeCacheAttributes;
import org.sonatype.nexus.repository.rest.api.model.ProxyAttributes;
import org.sonatype.nexus.repository.rest.api.model.ReplicationAttributes;
import org.sonatype.nexus.repository.rest.api.model.SimpleApiGroupRepository;
import org.sonatype.nexus.repository.rest.api.model.SimpleApiHostedRepository;
import org.sonatype.nexus.repository.rest.api.model.SimpleApiProxyRepository;
import org.sonatype.nexus.repository.rest.api.model.StorageAttributes;

/**
 * Docker repositories as the REST API returns them.
 */
public final class DockerApiRepositories
{
  private DockerApiRepositories() {
  }

  public static class Hosted
      extends SimpleApiHostedRepository
  {
    private final DockerAttributes docker;

    public Hosted(
        final String name,
        final String url,
        final Boolean online,
        final DockerHostedStorageAttributes storage,
        final CleanupPolicyAttributes cleanup,
        final ComponentAttributes component,
        final DockerAttributes docker)
    {
      super(name, DockerFormat.NAME, url, online, storage, cleanup, component);
      this.docker = docker;
    }

    public DockerAttributes getDocker() {
      return docker;
    }
  }

  public static class Proxy
      extends SimpleApiProxyRepository
  {
    private final DockerAttributes docker;

    private final DockerProxyAttributes dockerProxy;

    @SuppressWarnings("squid:S00107") // the representation mirrors the JSON document
    public Proxy(
        final String name,
        final String url,
        final Boolean online,
        final StorageAttributes storage,
        final CleanupPolicyAttributes cleanup,
        final ProxyAttributes proxy,
        final NegativeCacheAttributes negativeCache,
        final HttpClientAttributes httpClient,
        final String routingRuleName,
        final ReplicationAttributes replication,
        final DockerAttributes docker,
        final DockerProxyAttributes dockerProxy)
    {
      super(name, DockerFormat.NAME, url, online, storage, cleanup, proxy, negativeCache, httpClient, routingRuleName,
          replication);
      this.docker = docker;
      this.dockerProxy = dockerProxy;
    }

    public DockerAttributes getDocker() {
      return docker;
    }

    public DockerProxyAttributes getDockerProxy() {
      return dockerProxy;
    }
  }

  public static class Group
      extends SimpleApiGroupRepository
  {
    private final DockerAttributes docker;

    public Group(
        final String name,
        final String url,
        final Boolean online,
        final StorageAttributes storage,
        final GroupAttributes group,
        final DockerAttributes docker)
    {
      super(name, DockerFormat.NAME, url, online, storage, group);
      this.docker = docker;
    }

    public DockerAttributes getDocker() {
      return docker;
    }
  }
}
