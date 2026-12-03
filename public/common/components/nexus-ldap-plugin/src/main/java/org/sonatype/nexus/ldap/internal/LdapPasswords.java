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

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;

/**
 * Compares a candidate password with a value of an LDAP password attribute, in the RFC 2307 {@code {SCHEME}value}
 * forms OpenLDAP and most directories store.
 */
final class LdapPasswords
{
  private static final Map<String, String> DIGESTS = Map.of(
      "SHA", "SHA-1", "SSHA", "SHA-1",
      "SHA256", "SHA-256", "SSHA256", "SHA-256",
      "SHA512", "SHA-512", "SSHA512", "SHA-512",
      "MD5", "MD5", "SMD5", "MD5");

  private LdapPasswords() {
  }

  /**
   * @param stored the attribute value, as JNDI returns it ({@code byte[]} or {@code String})
   */
  static boolean matches(final Object stored, final char[] candidate) {
    if (stored == null || candidate == null || candidate.length == 0) {
      return false;
    }
    String value = stored instanceof byte[] bytes ? new String(bytes, StandardCharsets.UTF_8) : stored.toString();
    byte[] password = utf8(candidate);
    try {
      if (!value.startsWith("{")) {
        return MessageDigest.isEqual(value.getBytes(StandardCharsets.UTF_8), password);
      }
      int end = value.indexOf('}');
      if (end < 0) {
        return false;
      }
      String scheme = value.substring(1, end).toUpperCase(Locale.ENGLISH);
      String encoded = value.substring(end + 1);
      if ("CLEARTEXT".equals(scheme) || "PLAIN".equals(scheme)) {
        return MessageDigest.isEqual(encoded.getBytes(StandardCharsets.UTF_8), password);
      }
      String algorithm = DIGESTS.get(scheme);
      if (algorithm == null) {
        // shortcut: {CRYPT} and other schemes are not supported, configure bind authentication (no password
        // attribute) for such directories
        return false;
      }
      byte[] decoded = Base64.getDecoder().decode(encoded.trim());
      MessageDigest digest = MessageDigest.getInstance(algorithm);
      int hashLength = digest.getDigestLength();
      boolean salted = scheme.startsWith("SS") || "SMD5".equals(scheme);
      if (decoded.length < hashLength || (!salted && decoded.length != hashLength)) {
        return false;
      }
      byte[] hash = Arrays.copyOf(decoded, hashLength);
      byte[] salt = Arrays.copyOfRange(decoded, hashLength, decoded.length);
      digest.update(password);
      digest.update(salt);
      return MessageDigest.isEqual(hash, digest.digest());
    }
    catch (IllegalArgumentException | NoSuchAlgorithmException e) {
      return false;
    }
    finally {
      Arrays.fill(password, (byte) 0);
    }
  }

  private static byte[] utf8(final char[] chars) {
    ByteBuffer buffer = StandardCharsets.UTF_8.encode(CharBuffer.wrap(chars));
    byte[] bytes = Arrays.copyOf(buffer.array(), buffer.limit());
    Arrays.fill(buffer.array(), (byte) 0);
    return bytes;
  }
}
