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
package org.sonatype.nexus.self.hosted.datastore;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.UnaryOperator;

import org.sonatype.nexus.bootstrap.entrypoint.configuration.ApplicationDirectories;
import org.sonatype.nexus.datastore.DataStoreConfigurationSource;
import org.sonatype.nexus.datastore.api.DataStoreConfiguration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import static com.google.common.base.Preconditions.checkArgument;
import static java.util.Locale.ENGLISH;
import static java.util.Objects.requireNonNull;
import static org.apache.commons.lang3.StringUtils.isBlank;
import static org.apache.commons.lang3.StringUtils.isNotBlank;
import static org.sonatype.nexus.common.jdbc.JdbcUrlRedactor.redactPassword;
import static org.sonatype.nexus.datastore.api.DataStoreManager.DEFAULT_DATASTORE_NAME;

/**
 * Configures the {@code nexus} data store from external settings, so it can live in PostgreSQL instead of the
 * embedded H2 database.
 * <p>
 * The source is enabled only when a {@code jdbcUrl} is configured; otherwise the embedded H2 default applies. Each
 * attribute ({@code jdbcUrl}, {@code username}, {@code password}, {@code schema}, {@code maximumPoolSize},
 * {@code advanced}) is resolved independently, first match wins:
 * <ol>
 * <li>environment variable {@code NEXUS_DATASTORE_NEXUS_<ATTRIBUTE>}, e.g. {@code NEXUS_DATASTORE_NEXUS_JDBCURL}</li>
 * <li>property {@code nexus.datastore.nexus.<attribute>} from {@code -D} or {@code $data-dir/etc/nexus.properties}</li>
 * <li>key {@code <attribute>} in {@code $data-dir/etc/fabric/nexus-store.properties}</li>
 * </ol>
 */
@Component
@Qualifier(DataStoreConfigurationPropertiesSource.PROPERTIES)
@Order(DataStoreConfigurationSource.ORDER_ENVIRONMENT_VALUES)
public class DataStoreConfigurationPropertiesSource
    implements DataStoreConfigurationSource
{
  static final String PROPERTIES = "properties";

  private static final Logger log = LoggerFactory.getLogger(DataStoreConfigurationPropertiesSource.class);

  private static final String JDBC_URL = "jdbcUrl";

  private static final List<String> ATTRIBUTES =
      List.of(JDBC_URL, "username", "password", "schema", "maximumPoolSize", "advanced");

  private final ApplicationDirectories directories;

  private final UnaryOperator<String> systemProperties;

  private final UnaryOperator<String> envVars;

  @Autowired
  public DataStoreConfigurationPropertiesSource(final ApplicationDirectories directories) {
    this(directories, System::getProperty, System::getenv);
  }

  DataStoreConfigurationPropertiesSource(
      final ApplicationDirectories directories,
      final UnaryOperator<String> systemProperties,
      final UnaryOperator<String> envVars)
  {
    this.directories = requireNonNull(directories);
    this.systemProperties = requireNonNull(systemProperties);
    this.envVars = requireNonNull(envVars);
  }

  @Override
  public String getName() {
    return "Properties";
  }

  @Override
  public boolean isEnabled() {
    return resolveAttributes().containsKey(JDBC_URL);
  }

  @Override
  public Iterable<String> browseStoreNames() {
    return isEnabled() ? Set.of(DEFAULT_DATASTORE_NAME) : Set.of();
  }

  @Override
  public DataStoreConfiguration load(final String storeName) {
    checkArgument(DEFAULT_DATASTORE_NAME.equalsIgnoreCase(storeName),
        "%s is not valid, %s is the only valid data store name", storeName, DEFAULT_DATASTORE_NAME);

    Map<String, String> attributes = resolveAttributes();
    checkArgument(attributes.containsKey(JDBC_URL), "No jdbcUrl configured for data store %s", storeName);

    DataStoreConfiguration configuration = new DataStoreConfiguration();
    configuration.setName(DEFAULT_DATASTORE_NAME);
    configuration.setType("jdbc");
    configuration.setSource(PROPERTIES);
    configuration.setAttributes(attributes);

    String jdbcUrl = attributes.get(JDBC_URL);
    log.info("Loaded '{}' data store configuration from properties ({})", storeName, redactPassword(jdbcUrl));
    warnIfEmbeddedDatabaseIsLeftBehind(jdbcUrl);

    return configuration;
  }

  private Map<String, String> resolveAttributes() {
    Properties storeFile = loadStoreFile();
    Map<String, String> attributes = new LinkedHashMap<>();
    for (String attribute : ATTRIBUTES) {
      String value = envVars.apply("NEXUS_DATASTORE_NEXUS_" + attribute.toUpperCase(ENGLISH));
      if (isBlank(value)) {
        // nexus.properties entries are copied into system properties at startup, after -D overrides
        value = systemProperties.apply("nexus.datastore.nexus." + attribute);
      }
      if (isBlank(value)) {
        value = storeFile.getProperty(attribute);
      }
      if (isNotBlank(value)) {
        attributes.put(attribute, value.trim());
      }
    }
    return attributes;
  }

  private Properties loadStoreFile() {
    Properties storeFile = new Properties();
    File file = new File(directories.getWorkDirectory("etc/fabric"), "nexus-store.properties");
    if (file.isFile()) {
      try (InputStream in = Files.newInputStream(file.toPath())) {
        storeFile.load(in);
      }
      catch (IOException e) {
        throw new UncheckedIOException("Failed to read " + file, e);
      }
    }
    return storeFile;
  }

  private void warnIfEmbeddedDatabaseIsLeftBehind(final String jdbcUrl) {
    File h2Database = new File(directories.getWorkDirectory("db", false), "nexus.mv.db");
    if (!jdbcUrl.startsWith("jdbc:h2:") && h2Database.isFile()) {
      log.warn("An embedded H2 database exists at {} but the configured data store is {}; its content is not "
          + "migrated and will not be used", h2Database, redactPassword(jdbcUrl));
    }
  }
}
