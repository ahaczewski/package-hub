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
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * How clients reach a docker repository.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class DockerAttributes
{
  @Schema(description = "Whether to allow clients to use the V1 API; not supported, always false", example = "false")
  private final Boolean v1Enabled;

  @Schema(description = "Whether to answer with a basic authentication challenge instead of the token protocol,"
      + " which also disables anonymous pulls", example = "true")
  private final Boolean forceBasicAuth;

  @Schema(description = "Port of an HTTP connector dedicated to this repository", example = "8082")
  @Min(1)
  @Max(65535)
  private final Integer httpPort;

  @Schema(description = "Port of an HTTPS connector dedicated to this repository; needs HTTPS enabled in Jetty",
      example = "8083")
  @Min(1)
  @Max(65535)
  private final Integer httpsPort;

  @Schema(description = "Whether clients can reach the repository as <host>/<repository>/<image> on the main port",
      example = "true")
  private final Boolean pathEnabled;

  @JsonCreator
  public DockerAttributes(
      @JsonProperty("v1Enabled") @Nullable final Boolean v1Enabled,
      @JsonProperty("forceBasicAuth") @Nullable final Boolean forceBasicAuth,
      @JsonProperty("httpPort") @Nullable final Integer httpPort,
      @JsonProperty("httpsPort") @Nullable final Integer httpsPort,
      @JsonProperty("pathEnabled") @Nullable final Boolean pathEnabled)
  {
    this.v1Enabled = v1Enabled;
    this.forceBasicAuth = forceBasicAuth;
    this.httpPort = httpPort;
    this.httpsPort = httpsPort;
    this.pathEnabled = pathEnabled;
  }

  public Boolean getV1Enabled() {
    return v1Enabled;
  }

  public Boolean getForceBasicAuth() {
    return forceBasicAuth;
  }

  public Integer getHttpPort() {
    return httpPort;
  }

  public Integer getHttpsPort() {
    return httpsPort;
  }

  public Boolean getPathEnabled() {
    return pathEnabled;
  }

  static void write(@Nullable final DockerAttributes docker, final NestedAttributesMap target) {
    target.set("v1Enabled", false);
    target.set("forceBasicAuth", docker != null && Boolean.TRUE.equals(docker.forceBasicAuth));
    target.set("pathEnabled", docker == null || !Boolean.FALSE.equals(docker.pathEnabled));
    if (docker != null && docker.httpPort != null) {
      target.set("httpPort", docker.httpPort);
    }
    if (docker != null && docker.httpsPort != null) {
      target.set("httpsPort", docker.httpsPort);
    }
  }

  static DockerAttributes read(final NestedAttributesMap source) {
    Map<String, Object> docker = source.backing();
    return new DockerAttributes(false, bool(docker.get("forceBasicAuth"), false), integer(docker.get("httpPort")),
        integer(docker.get("httpsPort")), bool(docker.get("pathEnabled"), true));
  }

  private static boolean bool(@Nullable final Object value, final boolean fallback) {
    return value == null ? fallback : Boolean.parseBoolean(value.toString());
  }

  @Nullable
  private static Integer integer(@Nullable final Object value) {
    return value == null || value.toString().isBlank() ? null : Integer.valueOf(value.toString());
  }
}
