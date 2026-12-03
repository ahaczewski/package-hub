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

import java.util.List;

import org.sonatype.nexus.repository.npm.internal.NpmFormat;
import org.sonatype.nexus.repository.rest.SearchMapping;
import org.sonatype.nexus.repository.rest.SearchMappings;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static org.sonatype.nexus.repository.rest.sql.SearchField.FORMAT_FIELD_1;
import static org.sonatype.nexus.repository.rest.sql.SearchField.FORMAT_FIELD_2;
import static org.sonatype.nexus.repository.rest.sql.SearchField.FORMAT_FIELD_3;
import static org.sonatype.nexus.repository.rest.sql.SearchField.FORMAT_FIELD_4;
import static org.sonatype.nexus.repository.rest.sql.SearchField.NAMESPACE;

/**
 * npm search mappings; the attribute names are the criteria the search UIs send.
 *
 * @see NpmSearchCustomFieldContributor for how the format fields are populated
 * @since 3.7
 */
@Component
@Qualifier(NpmFormat.NAME)
public class NpmSearchMappings
    implements SearchMappings
{
  private static final List<SearchMapping> MAPPINGS = List.of(
      new SearchMapping("npm.scope", "group", "npm scope", NAMESPACE),
      new SearchMapping("npm.author", "assets.attributes.npm.author", "npm author", FORMAT_FIELD_1),
      new SearchMapping("npm.description", "assets.attributes.npm.description", "npm description", FORMAT_FIELD_2),
      new SearchMapping("npm.keywords", "assets.attributes.npm.keywords", "npm keywords", FORMAT_FIELD_3),
      new SearchMapping("npm.license", "assets.attributes.npm.license", "npm license", FORMAT_FIELD_4));

  @Override
  public Iterable<SearchMapping> get() {
    return MAPPINGS;
  }
}
