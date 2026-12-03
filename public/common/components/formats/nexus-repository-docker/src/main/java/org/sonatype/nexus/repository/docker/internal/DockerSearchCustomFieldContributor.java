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

import java.util.Map;

import org.sonatype.nexus.repository.content.Asset;
import org.sonatype.nexus.repository.content.search.sql.SearchCustomFieldContributor;
import org.sonatype.nexus.repository.docker.DockerFormat;
import org.sonatype.nexus.repository.search.sql.SearchRecord;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static org.sonatype.nexus.repository.docker.internal.DockerPaths.P_CONTENT_DIGEST;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.P_IMAGE_NAME;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.P_IMAGE_TAG;

@Component
@Qualifier(DockerFormat.NAME)
public class DockerSearchCustomFieldContributor
    implements SearchCustomFieldContributor
{
  @Override
  public void populateSearchCustomFields(final SearchRecord searchTableData, final Asset asset) {
    if (!(asset.attributes().get(DockerFormat.NAME) instanceof Map<?, ?> attributes)) {
      return;
    }
    if (attributes.get(P_IMAGE_NAME) instanceof String name) {
      searchTableData.addFormatFieldValue1(name);
    }
    if (attributes.get(P_IMAGE_TAG) instanceof String tag) {
      searchTableData.addFormatFieldValue2(tag);
    }
    if (attributes.get(P_CONTENT_DIGEST) instanceof String digest) {
      searchTableData.addFormatFieldValue3(digest);
    }
  }
}
