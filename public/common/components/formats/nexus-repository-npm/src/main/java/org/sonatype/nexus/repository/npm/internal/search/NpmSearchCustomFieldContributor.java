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
package org.sonatype.nexus.repository.npm.internal.search;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Consumer;

import org.sonatype.nexus.repository.content.Asset;
import org.sonatype.nexus.repository.content.search.sql.SearchCustomFieldContributor;
import org.sonatype.nexus.repository.npm.internal.NpmFormat;
import org.sonatype.nexus.repository.search.sql.SearchRecord;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static org.sonatype.nexus.repository.npm.internal.NpmAttributes.P_AUTHOR;
import static org.sonatype.nexus.repository.npm.internal.NpmAttributes.P_DESCRIPTION;
import static org.sonatype.nexus.repository.npm.internal.NpmAttributes.P_KEYWORDS;
import static org.sonatype.nexus.repository.npm.internal.NpmAttributes.P_LICENSE;

/**
 * Indexes tarball package.json metadata into the format fields declared by {@link NpmSearchMappings}.
 */
@Component
@Qualifier(NpmFormat.NAME)
public class NpmSearchCustomFieldContributor
    implements SearchCustomFieldContributor
{
  @Override
  public void populateSearchCustomFields(final SearchRecord searchTableData, final Asset asset) {
    if (!(asset.attributes().get(NpmFormat.NAME) instanceof Map<?, ?> attributes)) {
      return;
    }
    add(attributes, P_AUTHOR, searchTableData::addFormatFieldValue1);
    add(attributes, P_DESCRIPTION, searchTableData::addFormatFieldValue2);
    add(attributes, P_KEYWORDS, searchTableData::addFormatFieldValue3);
    add(attributes, P_LICENSE, searchTableData::addFormatFieldValue4);
    // package keywords are stored space separated; each one makes the package findable by a plain search
    add(attributes, P_KEYWORDS, keywords -> Arrays.stream(keywords.split("\s+")).forEach(searchTableData::addKeyword));
  }

  private static void add(final Map<?, ?> attributes, final String key, final Consumer<String> field) {
    if (attributes.get(key) instanceof String value && !value.isBlank()) {
      field.accept(value);
    }
  }
}
