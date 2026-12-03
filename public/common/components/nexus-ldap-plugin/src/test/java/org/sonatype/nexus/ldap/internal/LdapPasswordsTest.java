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
package org.sonatype.nexus.ldap.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

import org.junit.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

public class LdapPasswordsTest
{
  @Test
  public void matchesPlainAndHashedSchemes() throws Exception {
    assertThat(LdapPasswords.matches("pw", "pw".toCharArray()), is(true));
    assertThat(LdapPasswords.matches("pw".getBytes(StandardCharsets.UTF_8), "pw".toCharArray()), is(true));
    assertThat(LdapPasswords.matches("{CLEARTEXT}pw", "pw".toCharArray()), is(true));
    assertThat(LdapPasswords.matches(hashed("SHA", "SHA-1", "pw", ""), "pw".toCharArray()), is(true));
    assertThat(LdapPasswords.matches(hashed("SSHA", "SHA-1", "pw", "salt"), "pw".toCharArray()), is(true));
    assertThat(LdapPasswords.matches(hashed("ssha512", "SHA-512", "pw", "s4lt"), "pw".toCharArray()), is(true));
    assertThat(LdapPasswords.matches(hashed("SMD5", "MD5", "zażółć", "xy"), "zażółć".toCharArray()), is(true));
  }

  @Test
  public void rejectsWrongEmptyMalformedAndUnsupported() throws Exception {
    assertThat(LdapPasswords.matches("pw", "PW".toCharArray()), is(false));
    assertThat(LdapPasswords.matches("pw", new char[0]), is(false));
    assertThat(LdapPasswords.matches("", new char[0]), is(false));
    assertThat(LdapPasswords.matches(null, "pw".toCharArray()), is(false));
    assertThat(LdapPasswords.matches(hashed("SSHA", "SHA-1", "pw", "salt"), "other".toCharArray()), is(false));
    // an unsalted scheme must not accept a salted value
    assertThat(LdapPasswords.matches(hashed("SSHA", "SHA-1", "pw", "salt").replace("SSHA", "SHA"),
        "pw".toCharArray()), is(false));
    assertThat(LdapPasswords.matches("{SHA}not-base64!", "pw".toCharArray()), is(false));
    assertThat(LdapPasswords.matches("{CRYPT}$1$abc$def", "pw".toCharArray()), is(false));
    assertThat(LdapPasswords.matches("{SHA", "pw".toCharArray()), is(false));
  }

  private static String hashed(final String scheme, final String algorithm, final String password, final String salt)
      throws Exception
  {
    MessageDigest digest = MessageDigest.getInstance(algorithm);
    digest.update(password.getBytes(StandardCharsets.UTF_8));
    digest.update(salt.getBytes(StandardCharsets.UTF_8));
    byte[] hash = digest.digest();
    byte[] value = new byte[hash.length + salt.length()];
    System.arraycopy(hash, 0, value, 0, hash.length);
    System.arraycopy(salt.getBytes(StandardCharsets.UTF_8), 0, value, hash.length, salt.length());
    return "{" + scheme + "}" + Base64.getEncoder().encodeToString(value);
  }
}
