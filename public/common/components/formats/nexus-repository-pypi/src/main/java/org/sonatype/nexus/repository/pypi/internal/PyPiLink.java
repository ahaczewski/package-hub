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

import static java.util.Objects.requireNonNull;

/**
 * A link in a PyPI simple index page.
 *
 * @param file       the link text: the file name for project pages, the project name for the root index
 * @param link       the href
 * @param attributes the {@code data-*} attributes of the anchor (PEP 503 {@code data-requires-python}, PEP 592
 *                   {@code data-yanked}, PEP 658/714 {@code data-core-metadata}...), in order of appearance,
 *                   with unescaped values
 * @since 3.1
 */
public record PyPiLink(String file, String link, Map<String, String> attributes)
{
  public PyPiLink {
    requireNonNull(file);
    requireNonNull(link);
    attributes = Map.copyOf(requireNonNull(attributes));
  }

  public PyPiLink(final String file, final String link) {
    this(file, link, Map.of());
  }

  public PyPiLink withLink(final String newLink) {
    return new PyPiLink(file, newLink, attributes);
  }
}
