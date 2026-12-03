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

import jakarta.inject.Provider;
import javax.annotation.Nonnull;

import org.sonatype.nexus.common.upgrade.AvailabilityVersion;
import org.sonatype.nexus.repository.Format;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.Type;
import org.sonatype.nexus.repository.docker.DockerFormat;
import org.sonatype.nexus.repository.group.GroupFacet;
import org.sonatype.nexus.repository.types.GroupType;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

@AvailabilityVersion(from = "1.0")
@Component
@Qualifier(DockerGroupRecipe.NAME)
public class DockerGroupRecipe
    extends DockerRecipeSupport
{
  public static final String NAME = "docker-group";

  private final Provider<GroupFacet> groupFacet;

  private final DockerGroupHandler groupHandler;

  @Autowired
  public DockerGroupRecipe(
      @Qualifier(GroupType.NAME) final Type type,
      @Qualifier(DockerFormat.NAME) final Format format,
      @Qualifier("default") final Provider<GroupFacet> groupFacet,
      final DockerGroupHandler groupHandler)
  {
    super(type, format);
    this.groupFacet = requireNonNull(groupFacet);
    this.groupHandler = requireNonNull(groupHandler);
  }

  @Override
  public void apply(@Nonnull final Repository repository) throws Exception {
    repository.attach(contentFacet.get());
    repository.attach(securityFacet.get());
    repository.attach(configure(viewFacet.get(), route().handler(groupHandler)));
    repository.attach(groupFacet.get());
    repository.attach(browseFacet.get());
    repository.attach(connectorFacet.get());
  }
}
