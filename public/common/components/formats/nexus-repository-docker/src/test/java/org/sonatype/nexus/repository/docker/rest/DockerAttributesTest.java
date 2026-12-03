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

import java.util.HashMap;

import org.sonatype.nexus.common.collect.NestedAttributesMap;

import org.junit.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;

public class DockerAttributesTest
{
  @Test
  public void absentSettingsMeanPathRoutingWithTokens() {
    NestedAttributesMap stored = new NestedAttributesMap("docker", new HashMap<>());
    DockerAttributes.write(null, stored);

    DockerAttributes read = DockerAttributes.read(stored);

    assertThat(read.getPathEnabled(), is(true));
    assertThat(read.getForceBasicAuth(), is(false));
    assertThat(read.getV1Enabled(), is(false));
    assertThat(read.getHttpPort(), nullValue());
    assertThat(read.getHttpsPort(), nullValue());
  }

  @Test
  public void settingsSurviveARoundTripExceptV1() {
    NestedAttributesMap stored = new NestedAttributesMap("docker", new HashMap<>());
    DockerAttributes.write(new DockerAttributes(true, true, 8082, 8083, false), stored);

    DockerAttributes read = DockerAttributes.read(stored);

    assertThat(read.getPathEnabled(), is(false));
    assertThat(read.getForceBasicAuth(), is(true));
    assertThat(read.getV1Enabled(), is(false));
    assertThat(read.getHttpPort(), is(8082));
    assertThat(read.getHttpsPort(), is(8083));
  }

  @Test
  public void portsSavedByTheUiAsStringsAreRead() {
    HashMap<String, Object> backing = new HashMap<>();
    backing.put("httpPort", "8082");
    backing.put("httpsPort", "");

    DockerAttributes read = DockerAttributes.read(new NestedAttributesMap("docker", backing));

    assertThat(read.getHttpPort(), is(8082));
    assertThat(read.getHttpsPort(), nullValue());
    assertThat(read.getPathEnabled(), is(true));
  }

  @Test
  public void proxyIndexTypeDefaultsToRegistry() {
    NestedAttributesMap stored = new NestedAttributesMap("dockerProxy", new HashMap<>());
    DockerProxyAttributes.write(null, stored);

    assertThat(DockerProxyAttributes.read(stored).getIndexType(), is("REGISTRY"));
    assertThat(DockerProxyAttributes.read(stored).getIndexUrl(), nullValue());
  }
}
