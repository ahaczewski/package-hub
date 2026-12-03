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
package org.sonatype.nexus.common.text;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

import com.google.common.io.BaseEncoding;

import static java.util.Objects.requireNonNull;

/**
 * String helpers.
 *
 * @since 3.0
 */
public final class Strings2
{
  /**
   * Platform new-line separator.
   */
  public static final String NL = System.lineSeparator();

  /**
   * Password mask.
   */
  public static final String MASK = "****";

  // names start only at a token boundary and are matched possessively, keeping the scan linear
  private static final Pattern ASSIGNMENT = Pattern.compile("(?<![\\w.\\-])([\\w.\\-]++)=");

  private static final List<String> SENSITIVE_NAME_PARTS =
      List.of("password", "secret", "token", "sign", "auth", "cred", "key", "pass");

  /**
   * Empty string
   */
  public static final String EMPTY = "";

  private Strings2() {
    // empty
  }

  /**
   * Returns {@code true} if given string is null, or length is zero.
   */
  public static boolean isEmpty(@Nullable final String value) {
    return value == null || value.length() == 0;
  }

  /**
   * Returns {@code true} if given string is null, or length is zero after {@link String#trim()}.
   */
  public static boolean isBlank(@Nullable final String value) {
    // TODO: Consider using Character.isWhitespace() to determine blank-ness for commons-lang/plexus-utils impl parity
    return value == null || value.trim().length() == 0;
  }

  /**
   * Returns {@code true} if given string is not null, or length is greater tan zero after {@link String#trim()}.
   */
  public static boolean notBlank(@Nullable final String value) {
    return !isBlank(value);
  }

  /**
   * Returns standard password {@link #MASK} for given value unless null.
   */
  @Nullable
  public static String mask(@Nullable final String password) {
    if (password != null) {
      return MASK;
    }
    return null;
  }

  /**
   * Masks the value of every {@code name=value} assignment inside {@code text} whose name looks like it holds a
   * credential (contains password, secret, token, key, ...; case-insensitive), e.g. JVM options or JDBC URLs.
   * The value ends at whitespace or {@code &}; other text, including assignments nested in a harmless value such as
   * a JDBC URL in a JVM option, is scanned the same way.
   */
  public static String maskInlineSecrets(final String text) {
    Matcher matcher = ASSIGNMENT.matcher(text);
    StringBuilder result = new StringBuilder();
    int copied = 0;
    while (matcher.find()) {
      String lowerCaseName = matcher.group(1).toLowerCase(Locale.ENGLISH);
      if (SENSITIVE_NAME_PARTS.stream().anyMatch(lowerCaseName::contains)) {
        int valueEnd = matcher.end();
        while (valueEnd < text.length() && !Character.isWhitespace(text.charAt(valueEnd))
            && text.charAt(valueEnd) != '&') {
          valueEnd++;
        }
        result.append(text, copied, matcher.end()).append(MASK);
        copied = valueEnd;
        matcher.region(valueEnd, text.length());
      }
    }
    return result.append(text, copied, text.length()).toString();
  }

  /**
   * Returns lower-case {@link Locale#ENGLISH} string.
   */
  public static String lower(final String value) {
    requireNonNull(value);
    return value.toLowerCase(Locale.ENGLISH);
  }

  /**
   * Returns upper-case {@link Locale#ENGLISH} string.
   */
  public static String upper(final String value) {
    requireNonNull(value);
    return value.toUpperCase(Locale.ENGLISH);
  }

  /**
   * Converts bytes into a UTF-8 encoded string.
   */
  public static String utf8(final byte[] bytes) {
    return new String(bytes, StandardCharsets.UTF_8);
  }

  /**
   * Converts a string into UTF-8 encoded bytes.
   */
  public static byte[] utf8(final String string) {
    return string.getBytes(StandardCharsets.UTF_8);
  }

  /**
   * Encode separator into input at given delay.
   */
  public static String encodeSeparator(final String input, final char separator, final int delay) {
    StringBuilder buff = new StringBuilder();

    int i = 0;
    for (char c : input.toCharArray()) {
      if (i != 0 && i % delay == 0) {
        buff.append(separator);
      }
      buff.append(c);
      i++;
    }

    return buff.toString();
  }

  /**
   * Decode Base-64 UTF-8 string.
   */
  public static String decodeBase64(final String value) {
    return utf8(BaseEncoding.base64().decode(value));
  }

  /**
   * Encode Base-64 UTF-8 string.
   */
  public static String encodeBase64(final String value) {
    return BaseEncoding.base64().encode(utf8(value));
  }

  public static String capitalize(final String value) {
    if (value == null || value.length() < 1) {
      return value;
    }

    return Character.toTitleCase(value.charAt(0)) + value.substring(1);
  }
}
