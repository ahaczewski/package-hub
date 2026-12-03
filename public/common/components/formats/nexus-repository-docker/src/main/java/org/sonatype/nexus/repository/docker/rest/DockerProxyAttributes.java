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

import java.util.Map;

import javax.annotation.Nullable;

import org.sonatype.nexus.common.collect.NestedAttributesMap;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Which kind of registry a docker proxy points at. The remote URL itself is in {@code proxy.remoteUrl}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class DockerProxyAttributes
{
  @Schema(description = "Type of the remote index", allowableValues = {"HUB", "REGISTRY", "CUSTOM"}, example = "HUB")
  private final String indexType;

  @Schema(description = "URL of the remote index, kept for compatibility; the registry protocol does not use it")
  private final String indexUrl;

  @JsonCreator
  public DockerProxyAttributes(
      @JsonProperty("indexType") @Nullable final String indexType,
      @JsonProperty("indexUrl") @Nullable final String indexUrl)
  {
    this.indexType = indexType;
    this.indexUrl = indexUrl;
  }

  public String getIndexType() {
    return indexType;
  }

  public String getIndexUrl() {
    return indexUrl;
  }

  static void write(@Nullable final DockerProxyAttributes dockerProxy, final NestedAttributesMap target) {
    target.set("indexType", dockerProxy != null && dockerProxy.indexType != null ? dockerProxy.indexType : "REGISTRY");
    if (dockerProxy != null && dockerProxy.indexUrl != null) {
      target.set("indexUrl", dockerProxy.indexUrl);
    }
  }

  static DockerProxyAttributes read(final NestedAttributesMap source) {
    Map<String, Object> dockerProxy = source.backing();
    Object indexUrl = dockerProxy.get("indexUrl");
    return new DockerProxyAttributes(String.valueOf(dockerProxy.getOrDefault("indexType", "REGISTRY")),
        indexUrl == null ? null : indexUrl.toString());
  }
}
