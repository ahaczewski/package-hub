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

import java.util.List;

import org.sonatype.nexus.repository.pypi.PyPiFormat;
import org.sonatype.nexus.repository.rest.SearchMapping;
import org.sonatype.nexus.repository.rest.SearchMappings;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static org.sonatype.nexus.repository.rest.sql.SearchField.FORMAT_FIELD_1;
import static org.sonatype.nexus.repository.rest.sql.SearchField.FORMAT_FIELD_2;
import static org.sonatype.nexus.repository.rest.sql.SearchField.FORMAT_FIELD_3;
import static org.sonatype.nexus.repository.rest.sql.SearchField.FORMAT_FIELD_4;

/**
 * PyPI search mappings; the attribute names are the criteria the search UIs send.
 *
 * @see PyPiSearchCustomFieldContributor for how the fields are populated
 * @since 3.next
 */
@Component
@Qualifier(PyPiFormat.NAME)
public class PyPiSearchMappings
    implements SearchMappings
{
  private static final List<SearchMapping> MAPPINGS = List.of(
      new SearchMapping("pypi.classifiers", "assets.attributes.pypi.classifiers", "PyPI classifiers", FORMAT_FIELD_1),
      new SearchMapping("pypi.description", "assets.attributes.pypi.description", "PyPI description", FORMAT_FIELD_2),
      new SearchMapping("pypi.keywords", "assets.attributes.pypi.keywords", "PyPI keywords", FORMAT_FIELD_3),
      new SearchMapping("pypi.summary", "assets.attributes.pypi.summary", "PyPI summary", FORMAT_FIELD_4));

  @Override
  public Iterable<SearchMapping> get() {
    return MAPPINGS;
  }
}
