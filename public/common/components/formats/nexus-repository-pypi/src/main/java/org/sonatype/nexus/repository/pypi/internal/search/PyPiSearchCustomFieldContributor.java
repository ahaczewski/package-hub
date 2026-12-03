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
package org.sonatype.nexus.repository.pypi.internal.search;

import java.util.Map;
import java.util.Optional;

import org.sonatype.nexus.repository.content.Asset;
import org.sonatype.nexus.repository.search.sql.SearchRecord;
import org.sonatype.nexus.repository.content.search.sql.SearchCustomFieldContributor;
import org.sonatype.nexus.repository.pypi.PyPiFormat;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static org.sonatype.nexus.repository.pypi.PyPiAttributes.P_CLASSIFIERS;
import static org.sonatype.nexus.repository.pypi.PyPiAttributes.P_DESCRIPTION;
import static org.sonatype.nexus.repository.pypi.PyPiAttributes.P_KEYWORDS;
import static org.sonatype.nexus.repository.pypi.PyPiAttributes.P_NAME;
import static org.sonatype.nexus.repository.pypi.PyPiAttributes.P_SUMMARY;
import static org.sonatype.nexus.repository.pypi.PyPiPathUtils.normalizeName;

/**
 * Indexes PyPI package metadata into the format fields declared by {@link PyPiSearchMappings}.
 *
 * @since 3.next
 */
@Component
@Qualifier(PyPiFormat.NAME)
public class PyPiSearchCustomFieldContributor
    implements SearchCustomFieldContributor
{
  @Override
  public void populateSearchCustomFields(final SearchRecord searchTableData, final Asset asset) {
    if (!(asset.attributes().get(PyPiFormat.NAME) instanceof Map<?, ?> attributes)) {
      return;
    }
    value(attributes, P_CLASSIFIERS).ifPresent(searchTableData::addFormatFieldValue1);
    value(attributes, P_DESCRIPTION).ifPresent(searchTableData::addFormatFieldValue2);
    value(attributes, P_KEYWORDS).ifPresent(searchTableData::addFormatFieldValue3);
    value(attributes, P_SUMMARY).ifPresent(searchTableData::addFormatFieldValue4);

    // PEP 503 treats '-', '_' and '.' as equivalent, so make every spelling of the name findable
    value(attributes, P_NAME).ifPresent(name -> {
      searchTableData.addKeyword(normalizeName(name, "-"));
      searchTableData.addKeyword(normalizeName(name, "_"));
      searchTableData.addKeyword(normalizeName(name, "."));
    });
  }

  private static Optional<String> value(final Map<?, ?> attributes, final String key) {
    return attributes.get(key) instanceof String value && !value.isBlank() ? Optional.of(value) : Optional.empty();
  }
}
