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
package org.sonatype.nexus.common.jdbc;

import org.junit.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.sonatype.nexus.common.jdbc.JdbcUrlRedactor.redactPassword;

public class JdbcUrlRedactorTest
{
  @Test
  public void redactsPasswordsContainingRegexMetacharacters() {
    assertThat(redactPassword("jdbc:postgresql://db/nexus?password=p+(ss&user=nexus"),
        is("jdbc:postgresql://db/nexus?password=**REDACTED**&user=nexus"));
    assertThat(redactPassword("jdbc:postgresql://db/nexus?user=nexus&password=a$1\\b"),
        is("jdbc:postgresql://db/nexus?user=nexus&password=**REDACTED**"));
  }

  @Test
  public void leavesUrlsWithoutPasswordUnchanged() {
    assertThat(redactPassword("jdbc:postgresql://db:5432/nexus"), is("jdbc:postgresql://db:5432/nexus"));
  }
}
