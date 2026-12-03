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

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.sonatype.nexus.common.template.TemplateHelper;
import org.sonatype.nexus.common.template.TemplateParameters;
import org.sonatype.nexus.repository.pypi.PyPiPathUtils;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Attribute;
import org.jsoup.nodes.Element;

import static java.util.Objects.requireNonNull;

/**
 * Utility methods for reading, rewriting and rendering PyPI simple index pages (PEP 503).
 *
 * @since 3.1
 */
public final class PyPiIndexUtils
{
  public static final String RELATIVE_PREFIX = "../../";

  private static final String DATA_ATTRIBUTE_PREFIX = "data-";

  /**
   * Returns the links of an index page in order of appearance.
   */
  public static List<PyPiLink> extractLinksFromIndex(final InputStream in) throws IOException {
    requireNonNull(in);
    return extractLinksFromIndex(new String(in.readAllBytes(), StandardCharsets.UTF_8));
  }

  /**
   * Returns the links of an index page in order of appearance, keeping their {@code data-*} attributes.
   */
  public static List<PyPiLink> extractLinksFromIndex(final String html) {
    requireNonNull(html);
    return Jsoup.parse(html).select("a[href]").stream()
        .map(PyPiIndexUtils::toLink)
        .toList();
  }

  private static PyPiLink toLink(final Element anchor) {
    Map<String, String> attributes = new LinkedHashMap<>();
    for (Attribute attribute : anchor.attributes()) {
      if (attribute.getKey().startsWith(DATA_ATTRIBUTE_PREFIX)) {
        attributes.put(attribute.getKey(), attribute.getValue());
      }
    }
    return new PyPiLink(anchor.text().trim(), anchor.attr("href"), attributes);
  }

  /**
   * Renders the simple index page of a project, links in iteration order.
   */
  public static String buildIndexPage(final TemplateHelper helper, final String name, final Collection<PyPiLink> links) {
    requireNonNull(helper);
    requireNonNull(name);
    requireNonNull(links);
    TemplateParameters params = helper.parameters();
    params.set("name", name);
    params.set("assets", links.stream().map(PyPiIndexUtils::linkToMap).toList());
    return helper.render(template("pypi-index.vm"), params);
  }

  /**
   * Renders the simple root index page, links in iteration order.
   */
  public static String buildRootIndexPage(final TemplateHelper helper, final Collection<PyPiLink> links) {
    requireNonNull(helper);
    requireNonNull(links);
    TemplateParameters params = helper.parameters();
    params.set("assets", links.stream().map(PyPiIndexUtils::linkToMap).toList());
    return helper.render(template("pypi-root-index.vm"), params);
  }

  private static URL template(final String name) {
    return PyPiIndexUtils.class.getResource(name);
  }

  private static Map<String, Object> linkToMap(final PyPiLink link) {
    // sorted so that rendering is deterministic
    return Map.of(
        "link", link.link(),
        "file", link.file(),
        "attributes", new TreeMap<>(link.attributes()));
  }

  /**
   * Checks that an upstream project page lists files of the project, to avoid caching error or placeholder pages.
   */
  public static boolean validateIndexLinks(final String packageName, final List<PyPiLink> links) {
    String normalizedPackageName = PyPiPathUtils.normalizeName(packageName);
    return links.stream()
        .map(link -> PyPiPathUtils.normalizeName(link.file()))
        .anyMatch(file -> file.startsWith(normalizedPackageName));
  }

  /**
   * Rewrites the links of an upstream project page so that they point at the repository's package paths,
   * keeping the hash fragment and the {@code data-*} attributes.
   */
  public static List<PyPiLink> makeIndexLinksNexusPaths(final String name, final InputStream in) throws IOException {
    return makePackageLinksNexusPaths(name, extractLinksFromIndex(in));
  }

  static List<PyPiLink> makePackageLinksNexusPaths(final String name, final List<PyPiLink> links) {
    return links.stream()
        .map(link -> {
          String filename = link.file();
          String version = PyPiFileUtils.extractVersionFromFilename(filename);
          String result = RELATIVE_PREFIX + PyPiPathUtils.packagesPath(name, version, filename);
          int hashIndex = link.link().indexOf('#');
          if (hashIndex != -1) {
            result += link.link().substring(hashIndex);
          }
          return link.withLink(result);
        })
        .toList();
  }

  /**
   * Rewrites the links of an upstream root index page so that they are relative to the repository's root index.
   */
  public static List<PyPiLink> makeRootIndexRelative(final InputStream in) throws IOException {
    return makeRootIndexLinksRelative(extractLinksFromIndex(in));
  }

  static List<PyPiLink> makeRootIndexLinksRelative(final List<PyPiLink> links) {
    return links.stream()
        .map(link -> link.link().contains("/simple/") ? link.withLink(link.link().split("/simple/")[1]) : link)
        .toList();
  }

  private PyPiIndexUtils() {
    // empty
  }
}
