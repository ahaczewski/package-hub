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

import org.sonatype.nexus.repository.content.Asset;
import org.sonatype.nexus.repository.content.Component;
import org.sonatype.nexus.repository.content.utils.PreReleaseEvaluator;
import org.sonatype.nexus.repository.npm.internal.NpmFormat;

import org.springframework.beans.factory.annotation.Qualifier;

/**
 * A semver pre-release version has a hyphen before any build metadata, e.g. {@code 1.0.0-beta.1+build.5}.
 */
@org.springframework.stereotype.Component
@Qualifier(NpmFormat.NAME)
public class NpmPreReleaseEvaluator
    implements PreReleaseEvaluator
{
  @Override
  public boolean isPreRelease(final Component component, final Iterable<Asset> assets) {
    String version = component.version();
    int build = version.indexOf('+');
    return (build < 0 ? version : version.substring(0, build)).contains("-");
  }
}
