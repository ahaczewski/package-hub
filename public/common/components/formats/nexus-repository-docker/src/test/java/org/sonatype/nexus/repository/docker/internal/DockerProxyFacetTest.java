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
package org.sonatype.nexus.repository.docker.internal;

import java.net.URI;

import org.junit.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.sonatype.nexus.repository.docker.internal.DockerProxyFacet.trustedRealm;

public class DockerProxyFacetTest
{
  @Test
  public void credentialsGoToTheRegistryAndItsSiblings() {
    assertThat(trusted("https://registry-1.docker.io", "https://auth.docker.io/token"), is(true));
    assertThat(trusted("https://ghcr.io", "https://ghcr.io/token"), is(true));
    assertThat(trusted("https://registry.gitlab.com", "https://gitlab.com/jwt/auth"), is(true));
    assertThat(trusted("http://localhost:5000", "http://localhost:5000/token"), is(true));
  }

  @Test
  public void credentialsDoNotGoElsewhere() {
    assertThat(trusted("https://registry-1.docker.io", "https://attacker.example/token"), is(false));
    assertThat(trusted("https://registry-1.docker.io", "http://auth.docker.io/token"), is(false));
    assertThat(trusted("https://quay.io", "https://evil.io/token"), is(false));
    assertThat(trusted("https://registry-1.docker.io", "https://docker.io.attacker.example/token"), is(false));
    assertThat(trusted("http://localhost:5000", "http://other:5000/token"), is(false));
    assertThat(trusted("https://example.co.uk", "https://attacker.co.uk/token"), is(false));
    assertThat(trusted("https://10.0.0.5", "https://1.0.0.5/token"), is(false));
  }

  private static boolean trusted(final String registry, final String realm) {
    return trustedRealm(URI.create(registry), URI.create(realm));
  }
}
