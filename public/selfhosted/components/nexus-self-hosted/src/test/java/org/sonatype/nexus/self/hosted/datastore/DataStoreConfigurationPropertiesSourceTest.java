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
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;

import org.sonatype.nexus.bootstrap.entrypoint.configuration.ApplicationDirectories;
import org.sonatype.nexus.datastore.api.DataStoreConfiguration;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import static java.util.Collections.emptyMap;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.emptyIterable;
import static org.hamcrest.Matchers.is;
import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.when;
import static org.sonatype.nexus.datastore.api.DataStoreManager.DEFAULT_DATASTORE_NAME;

@RunWith(MockitoJUnitRunner.Silent.class)
public class DataStoreConfigurationPropertiesSourceTest
{
  private static final String PG_URL = "jdbc:postgresql://db:5432/nexus";

  @Rule
  public TemporaryFolder temporaryFolder = new TemporaryFolder();

  @Mock
  private ApplicationDirectories directories;

  private final Map<String, String> properties = new HashMap<>();

  private Map<String, String> envVars = emptyMap();

  private File fabricDir;

  @Before
  public void setUp() throws IOException {
    fabricDir = temporaryFolder.newFolder("etc", "fabric");
    when(directories.getWorkDirectory("etc/fabric")).thenReturn(fabricDir);
    when(directories.getWorkDirectory("db", false)).thenReturn(new File(temporaryFolder.getRoot(), "db"));
  }

  private DataStoreConfigurationPropertiesSource underTest() {
    return new DataStoreConfigurationPropertiesSource(directories, properties::get, envVars::get);
  }

  @Test
  public void disabledWhenNoJdbcUrlIsConfigured() {
    properties.put("nexus.datastore.nexus.username", "nexus");

    DataStoreConfigurationPropertiesSource source = underTest();

    assertThat(source.isEnabled(), is(false));
    assertThat(source.browseStoreNames(), emptyIterable());
  }

  @Test
  public void loadsTheNexusStoreFromProperties() {
    properties.put("nexus.datastore.nexus.jdbcUrl", PG_URL);
    properties.put("nexus.datastore.nexus.username", "nexus");
    properties.put("nexus.datastore.nexus.password", "secret");
    properties.put("nexus.datastore.nexus.schema", "repo");
    properties.put("nexus.datastore.nexus.maximumPoolSize", "20");
    properties.put("nexus.datastore.nexus.advanced", "socketTimeout=30");

    DataStoreConfigurationPropertiesSource source = underTest();
    DataStoreConfiguration configuration = source.load(DEFAULT_DATASTORE_NAME);

    assertThat(source.isEnabled(), is(true));
    assertThat(source.browseStoreNames(), contains(DEFAULT_DATASTORE_NAME));
    assertThat(configuration.getName(), is(DEFAULT_DATASTORE_NAME));
    assertThat(configuration.getType(), is("jdbc"));
    assertThat(configuration.getSource(), is(DataStoreConfigurationPropertiesSource.PROPERTIES));
    assertThat(configuration.getAttributes(), is(Map.of(
        "jdbcUrl", PG_URL,
        "username", "nexus",
        "password", "secret",
        "schema", "repo",
        "maximumPoolSize", "20",
        "advanced", "socketTimeout=30")));
  }

  @Test
  public void environmentVariablesOverrideIndividualProperties() {
    properties.put("nexus.datastore.nexus.jdbcUrl", PG_URL);
    properties.put("nexus.datastore.nexus.username", "nexus");
    properties.put("nexus.datastore.nexus.password", "from-properties");
    envVars = Map.of("NEXUS_DATASTORE_NEXUS_PASSWORD", "from-env");

    Map<String, String> attributes = underTest().load(DEFAULT_DATASTORE_NAME).getAttributes();

    assertThat(attributes, is(Map.of("jdbcUrl", PG_URL, "username", "nexus", "password", "from-env")));
  }

  @Test
  public void environmentVariablesAloneAreEnough() {
    envVars = Map.of(
        "NEXUS_DATASTORE_NEXUS_JDBCURL", PG_URL,
        "NEXUS_DATASTORE_NEXUS_USERNAME", "nexus",
        "NEXUS_DATASTORE_NEXUS_PASSWORD", "secret",
        "NEXUS_DATASTORE_NEXUS_MAXIMUMPOOLSIZE", "10");

    DataStoreConfigurationPropertiesSource source = underTest();

    assertThat(source.isEnabled(), is(true));
    assertThat(source.load(DEFAULT_DATASTORE_NAME).getAttributes(), is(Map.of(
        "jdbcUrl", PG_URL, "username", "nexus", "password", "secret", "maximumPoolSize", "10")));
  }

  @Test
  public void storePropertiesFileIsTheLowestPrecedenceFallback() throws IOException {
    Files.writeString(fabricDir.toPath().resolve("nexus-store.properties"),
        "jdbcUrl=" + PG_URL + "\nusername=file-user\npassword=file-secret\n");
    properties.put("nexus.datastore.nexus.username", "property-user");

    Map<String, String> attributes = underTest().load(DEFAULT_DATASTORE_NAME).getAttributes();

    assertThat(attributes, is(Map.of("jdbcUrl", PG_URL, "username", "property-user", "password", "file-secret")));
  }

  @Test
  public void valuesAreTakenLiterally() {
    properties.put("nexus.datastore.nexus.jdbcUrl", PG_URL);
    properties.put("nexus.datastore.nexus.password", "a${b}c");

    assertThat(underTest().load(DEFAULT_DATASTORE_NAME).getAttributes().get("password"), is("a${b}c"));
  }

  @Test
  public void blankValuesAreIgnored() {
    properties.put("nexus.datastore.nexus.jdbcUrl", " ");
    envVars = Map.of("NEXUS_DATASTORE_NEXUS_JDBCURL", "");

    assertThat(underTest().isEnabled(), is(false));
  }

  @Test
  public void onlyTheNexusStoreCanBeLoaded() {
    properties.put("nexus.datastore.nexus.jdbcUrl", PG_URL);

    DataStoreConfigurationPropertiesSource source = underTest();

    assertThrows(IllegalArgumentException.class, () -> source.load("other"));
  }
}
