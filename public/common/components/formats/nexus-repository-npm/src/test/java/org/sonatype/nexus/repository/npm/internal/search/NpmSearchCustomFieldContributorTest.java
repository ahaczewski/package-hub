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

import java.util.HashMap;
import java.util.Map;

import org.sonatype.nexus.common.collect.NestedAttributesMap;
import org.sonatype.nexus.repository.content.Asset;
import org.sonatype.nexus.repository.npm.internal.NpmFormatAttributesExtractor;
import org.sonatype.nexus.repository.search.sql.SearchRecord;

import org.junit.Test;

import static java.util.Arrays.asList;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class NpmSearchCustomFieldContributorTest
{
  private final NpmSearchCustomFieldContributor underTest = new NpmSearchCustomFieldContributor();

  @Test
  public void indexesPackageJsonMetadata() {
    Map<String, Object> packageJson = new HashMap<>();
    packageJson.put("name", "left-pad");
    packageJson.put("version", "1.0.0");
    packageJson.put("author", Map.of("name", "Jane Doe", "email", "jane@example.com"));
    packageJson.put("description", "pads strings");
    packageJson.put("keywords", asList("pad", "string"));
    packageJson.put("license", "MIT");
    SearchRecord record = mock(SearchRecord.class);

    underTest.populateSearchCustomFields(record, asset(packageJson));

    verify(record).addFormatFieldValue1("Jane Doe <jane@example.com>");
    verify(record).addFormatFieldValue2("pads strings");
    verify(record).addFormatFieldValue3("pad string");
    verify(record).addFormatFieldValue4("MIT");
    verify(record).addKeyword("pad");
    verify(record).addKeyword("string");
  }

  @Test
  public void skipsMissingMetadata() {
    SearchRecord record = mock(SearchRecord.class);

    underTest.populateSearchCustomFields(record, asset(Map.of("name", "left-pad", "version", "1.0.0")));

    verify(record, never()).addFormatFieldValue1(any());
    verify(record, never()).addFormatFieldValue2(any());
    verify(record, never()).addFormatFieldValue3(any());
    verify(record, never()).addFormatFieldValue4(any());
    verify(record, never()).addKeyword(any());
  }

  @Test
  public void ignoresAssetsWithoutNpmAttributes() {
    SearchRecord record = mock(SearchRecord.class);
    Asset asset = mock(Asset.class);
    when(asset.attributes()).thenReturn(new NestedAttributesMap("attributes", new HashMap<>()));

    underTest.populateSearchCustomFields(record, asset);

    verify(record, never()).addKeyword(any());
  }

  private static Asset asset(final Map<String, Object> packageJson) {
    NestedAttributesMap npm = new NestedAttributesMap("npm", new HashMap<>());
    new NpmFormatAttributesExtractor(packageJson).copyFormatAttributes(npm);
    NestedAttributesMap attributes = new NestedAttributesMap("attributes", new HashMap<>());
    attributes.set("npm", npm.backing());
    Asset asset = mock(Asset.class);
    when(asset.attributes()).thenReturn(attributes);
    return asset;
  }
}
