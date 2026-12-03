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
package org.sonatype.nexus.repository.npm.internal.search.v1;

import java.util.Arrays;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;


import org.sonatype.nexus.repository.view.Parameters;

import com.google.common.base.Strings;

/**
 * Extractor object allowing easy extraction of information from a {@code Parameters} object as they pertain to npm
 * V1 search, including substitution of sensible defaults.
 *
 * @since 3.7
 */
@Component
public class NpmSearchParameterExtractor
{
  protected final Logger log = LoggerFactory.getLogger(getClass());

  /**
   * Extracts the search terms from the npm search request text. Field qualifiers ({@code keywords:}, {@code author:},
   * {@code scope:}...) are dropped because the keyword search covers those fields; the {@code is:} and {@code not:}
   * filters have no equivalent and are ignored. Returns an empty string when no terms remain.
   */
  public String extractText(final Parameters parameters) {
    return Arrays.stream(Strings.nullToEmpty(parameters.get("text")).trim().split("\s+"))
        .filter(term -> !term.startsWith("is:") && !term.startsWith("not:"))
        .map(term -> term.substring(term.indexOf(':') + 1))
        .filter(term -> !term.isEmpty())
        .collect(Collectors.joining(" "));
  }

  /**
   * Extracts the size parameter, using a default of 20 when not supplied and 250 as a maximum value (following the
   * npm search V1 documentation as of this writing).
   */
  public int extractSize(final Parameters parameters) {
    int size = 20;
    String sizeParameter = Strings.nullToEmpty(parameters.get("size")).trim();
    if (!sizeParameter.isEmpty()) {
      try {
        size = Integer.parseInt(sizeParameter);
      }
      catch (NumberFormatException e) {
        log.debug("Invalid size encountered in search parameters {}, using default", parameters, e);
      }
      if (size < 1) {
        size = 1;
      }
      else if (size > 250) {
        size = 250;
      }
    }
    return size;
  }

  /**
   * Extracts the {@code from} parameter, assuming that the results returned should start at zero when not otherwise
   * specified.
   */
  public int extractFrom(final Parameters parameters) {
    int from = 0;
    String fromParameter = Strings.nullToEmpty(parameters.get("from")).trim();
    if (!fromParameter.isEmpty()) {
      try {
        from = Integer.parseInt(fromParameter);
      }
      catch (NumberFormatException e) {
        log.debug("Invalid from encountered in search parameters {}, using default", parameters, e);
      }
      if (from < 0) {
        from = 0;
      }
    }
    return from;
  }
}
