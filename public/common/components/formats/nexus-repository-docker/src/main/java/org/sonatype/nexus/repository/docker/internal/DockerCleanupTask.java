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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;

import org.sonatype.nexus.repository.Format;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.RepositoryTaskSupport;
import org.sonatype.nexus.repository.Type;
import org.sonatype.nexus.repository.docker.DockerFormat;
import org.sonatype.nexus.repository.types.GroupType;
import org.sonatype.nexus.scheduling.Cancelable;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Frees the storage of untagged manifests, unreferenced layers and abandoned uploads.
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class DockerCleanupTask
    extends RepositoryTaskSupport
    implements Cancelable
{
  public static final String GRACE_FIELD_ID = "deployOffset";

  private final Format dockerFormat;

  private final Type groupType;

  private final DockerUploads uploads;

  @Autowired
  public DockerCleanupTask(
      @Qualifier(DockerFormat.NAME) final Format dockerFormat,
      @Qualifier(GroupType.NAME) final Type groupType,
      final DockerUploads uploads)
  {
    this.dockerFormat = requireNonNull(dockerFormat);
    this.groupType = requireNonNull(groupType);
    this.uploads = requireNonNull(uploads);
  }

  @Override
  protected void execute(final Repository repository) {
    Duration grace = Duration.ofHours(getConfiguration().getInteger(GRACE_FIELD_ID, 24));
    int deleted;
    int abandoned;
    try {
      deleted = repository.facet(DockerContentFacet.class).deleteUnreferenced(grace);
      abandoned = uploads.purge(repository.getName(), grace);
    }
    catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    log.info("Deleted {} unused manifests and layers and {} incomplete uploads from {}", deleted, abandoned,
        repository.getName());
  }

  @Override
  protected boolean appliesTo(final Repository repository) {
    return dockerFormat.equals(repository.getFormat()) && !groupType.equals(repository.getType());
  }

  @Override
  public String getMessage() {
    return "Delete unused docker manifests, layers and incomplete uploads from " + getRepositoryField();
  }
}
