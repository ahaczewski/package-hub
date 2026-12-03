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
package org.sonatype.nexus.repository.npm.internal.httpclient;

import java.net.URI;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

class NpmRedirectStrategyTest
{
  @ParameterizedTest
  @CsvSource({
      "https://npm.example/a, https://npm.example:443/b, true",
      "http://my_registry:4873/a, http://my_registry:4873/b, true",
      "http://npm.example/a, https://npm.example/b, true",
      "https://npm.example/a, http://npm.example/b, false",
      "https://npm.example/a, https://npm.example:8443/b, false",
      "http://my_registry:4873/a, http://other_host:4873/b, false",
      "https://npm.example/a, https://cdn.example/b, false"
  })
  void credentialsOnlyFollowToTheSameServer(final URI from, final URI to, final boolean expected) {
    assertThat(NpmRedirectStrategy.sameOrigin(from, to), is(expected));
  }
}
