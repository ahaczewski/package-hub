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
package org.sonatype.nexus.repository.npm.internal.cleanup;

import java.util.List;

import org.sonatype.nexus.repository.content.Component;

import org.junit.jupiter.api.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NpmPreReleaseEvaluatorTest
{
  private final NpmPreReleaseEvaluator underTest = new NpmPreReleaseEvaluator();

  @Test
  void versionsWithAPreReleaseTagArePreReleases() {
    assertThat(isPreRelease("1.0.0-beta.1"), is(true));
    assertThat(isPreRelease("2.0.0-rc.1+build.5"), is(true));
  }

  @Test
  void releasesAreNotPreReleases() {
    assertThat(isPreRelease("1.0.0"), is(false));
    assertThat(isPreRelease("1.0.0+build-5"), is(false));
  }

  private boolean isPreRelease(final String version) {
    Component component = mock(Component.class);
    when(component.version()).thenReturn(version);
    return underTest.isPreRelease(component, List.of());
  }
}
