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
package org.sonatype.nexus.repository.pypi.internal;

import java.util.Map;

import org.sonatype.nexus.repository.pypi.PyPiPathUtils;

import org.junit.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;

public class PyPiFileUtilsTest
{
  private static final Map<String, String[]> NAME_AND_VERSION = Map.ofEntries(
      Map.entry("aldryn-addons-0.1.tar.gz", new String[]{"aldryn-addons", "0.1"}),
      Map.entry("SQLObject-3.0.0a2dev_20151224-py2.6.egg", new String[]{"SQLObject", "3.0.0a2dev_20151224"}),
      Map.entry("pyglet-1.2.4-py2-none-any.whl", new String[]{"pyglet", "1.2.4"}),
      Map.entry("anyit.djattributes-0.2.5-py2.6.egg", new String[]{"anyit.djattributes", "0.2.5"}),
      Map.entry("Twisted-16.1.1.tar.bz2", new String[]{"Twisted", "16.1.1"}),
      Map.entry("Twisted-16.1.1-cp27-none-win_amd64.whl", new String[]{"Twisted", "16.1.1"}),
      Map.entry("Twisted-11.1.0.win32-py2.7.msi", new String[]{"Twisted", "11.1.0.win32"}),
      Map.entry("Twisted-15.4.0.win-amd64-py2.7.exe", new String[]{"Twisted", "15.4.0.win"}),
      Map.entry("requests-2.32.3-py3-none-any.whl", new String[]{"requests", "2.32.3"}),
      Map.entry("name-version.foo", new String[]{"name", "version"}),
      Map.entry("name-version", new String[]{"name", "version"}));

  @Test
  public void extractsNameAndVersionFromFilenames() {
    NAME_AND_VERSION.forEach((filename, expected) -> {
      assertThat(filename, PyPiFileUtils.extractNameFromFilename(filename), equalTo(expected[0]));
      assertThat(filename, PyPiFileUtils.extractVersionFromFilename(filename), equalTo(expected[1]));
    });
  }

  @Test
  public void extractsCoordinatesFromPathsWithAndWithoutLeadingSlash() {
    for (String path : new String[]{"packages/sample/1.2.0/sample-1.2.0.tar.gz",
        "/packages/sample/1.2.0/sample-1.2.0.tar.gz"}) {
      assertThat(path, PyPiFileUtils.extractNameFromPath(path), equalTo("sample"));
      assertThat(path, PyPiFileUtils.extractVersionFromPath(path), equalTo("1.2.0"));
      assertThat(path, PyPiFileUtils.extractFilenameFromPath(path), equalTo("sample-1.2.0.tar.gz"));
    }
  }

  @Test
  public void normalizesNamesFollowingPep503() {
    Map.of(
        "some-name", "some-name",
        "Some_Name", "some-name",
        "some_name", "some-name",
        "some.name", "some-name",
        "some--name", "some-name",
        "some__name", "some-name",
        "some..name", "some-name",
        "Some._-Name", "some-name")
        .forEach((name, normalized) -> assertThat(name, PyPiPathUtils.normalizeName(name), equalTo(normalized)));
  }
}
