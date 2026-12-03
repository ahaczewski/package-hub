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

import org.sonatype.nexus.common.upgrade.AvailabilityVersion;
import org.sonatype.nexus.formfields.FormField;
import org.sonatype.nexus.formfields.NumberTextFormField;
import org.sonatype.nexus.formfields.RepositoryCombobox;
import org.sonatype.nexus.repository.docker.DockerFormat;
import org.sonatype.nexus.repository.types.GroupType;
import org.sonatype.nexus.scheduling.TaskDescriptorSupport;

import org.springframework.stereotype.Component;

import static org.sonatype.nexus.repository.RepositoryTaskSupport.REPOSITORY_NAME_FIELD_ID;
import static org.sonatype.nexus.repository.docker.internal.DockerCleanupTask.GRACE_FIELD_ID;

@AvailabilityVersion(from = "1.0")
@Component
public class DockerCleanupTaskDescriptor
    extends TaskDescriptorSupport
{
  public static final String TYPE_ID = "repository.docker.gc";

  public DockerCleanupTaskDescriptor() {
    super(TYPE_ID,
        DockerCleanupTask.class,
        "Docker - Delete unused manifests, layers and incomplete uploads",
        VISIBLE,
        EXPOSED,
        new RepositoryCombobox(
            REPOSITORY_NAME_FIELD_ID,
            "Repository",
            "Select the docker repository to clean up",
            FormField.MANDATORY)
            .includingAnyOfFormats(DockerFormat.NAME)
            .excludingAnyOfTypes(GroupType.NAME)
            .includeAnEntryForAllRepositories(),
        new NumberTextFormField(
            GRACE_FIELD_ID,
            "Grace period in hours",
            "Keep content younger than this many hours, so pushes in progress do not lose their layers",
            FormField.MANDATORY).withInitialValue(24).withMinimumValue(0));
  }
}
