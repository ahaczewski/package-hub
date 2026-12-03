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
package org.sonatype.nexus.repository.content.upgrades;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import org.sonatype.nexus.common.collect.NestedAttributesMap;
import org.sonatype.nexus.common.entity.EntityUUID;
import org.sonatype.nexus.datastore.api.DataSession;
import org.sonatype.nexus.datastore.mybatis.handlers.ExternalMetadataTypeHandler;
import org.sonatype.nexus.repository.Format;
import org.sonatype.nexus.repository.content.browse.store.example.TestBrowseNodeDAO;
import org.sonatype.nexus.repository.content.store.BlobRefTypeHandler;
import org.sonatype.nexus.repository.content.store.ContentRepositoryData;
import org.sonatype.nexus.repository.content.store.example.TestAssetBlobDAO;
import org.sonatype.nexus.repository.content.store.example.TestAssetDAO;
import org.sonatype.nexus.repository.content.store.example.TestComponentDAO;
import org.sonatype.nexus.repository.content.store.example.TestContentRepositoryDAO;
import org.sonatype.nexus.repository.content.upgrades.FormatIndexesRepeatableMigrationStep.Index;
import org.sonatype.nexus.testdb.DataSessionConfiguration;
import org.sonatype.nexus.testdb.DatabaseExtension;
import org.sonatype.nexus.testdb.DatabaseTest;
import org.sonatype.nexus.testdb.TestDataSessionSupplier;

import org.junit.jupiter.api.extension.ExtendWith;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.sonatype.nexus.datastore.api.DataStoreManager.DEFAULT_DATASTORE_NAME;
import static org.sonatype.nexus.repository.content.upgrades.FormatIndexesRepeatableMigrationStep.INDEXES;
import static org.sonatype.nexus.repository.content.upgrades.FormatIndexesRepeatableMigrationStep.MARKER;
import static org.sonatype.nexus.repository.content.upgrades.FormatIndexesRepeatableMigrationStep.RETAIN_INDEX;

@ExtendWith(DatabaseExtension.class)
class FormatIndexesRepeatableMigrationStepTest
{
  private static final Index PARENT_DISPLAY = INDEXES.stream()
      .filter(index -> index.suffix().equals("browse_node_parent_display"))
      .findFirst()
      .orElseThrow();

  @DataSessionConfiguration(daos = {TestContentRepositoryDAO.class, TestComponentDAO.class, TestAssetBlobDAO.class,
      TestAssetDAO.class, TestBrowseNodeDAO.class},
      typeHandlers = {BlobRefTypeHandler.class, ExternalMetadataTypeHandler.class}, postgresql = true)
  TestDataSessionSupplier sessionRule;

  private final FormatIndexesRepeatableMigrationStep underTest =
      new FormatIndexesRepeatableMigrationStep(List.of(format("test")), Set.of("test"));

  @DatabaseTest(postgresql = true)
  void givesAnAddedFormatEveryIndex() throws Exception {
    try (Connection connection = openConnection()) {
      assertThat(existing(connection, all())).isEmpty();

      underTest.migrate(connection);
      underTest.migrate(connection);

      assertThat(existing(connection, all())).containsExactlyInAnyOrderElementsOf(all());
    }
  }

  @DatabaseTest(postgresql = true)
  void leavesFormatsTheVersionedStepsIndexedAlone() throws Exception {
    try (Connection connection = openConnection()) {
      underTest.runStatement(connection, "CREATE INDEX idx_test_asset_kind ON test_asset (kind)");

      underTest.migrate(connection);

      assertThat(existing(connection, all())).containsExactly(MARKER);
    }
  }

  @DatabaseTest(postgresql = true)
  void survivesAnIndexThatCannotBeBuiltAndBuildsItOnceTheDataIsFixed() throws Exception {
    try (Connection connection = openConnection()) {
      int repositoryId = createRepository();
      insertBrowseNode(connection, repositoryId, "/a");
      insertBrowseNode(connection, repositoryId, "/b");

      underTest.migrate(connection);

      List<Index> built = existing(connection, all());
      assertThat(built).doesNotContain(PARENT_DISPLAY, MARKER).hasSize(all().size() - 2);
      // indexExists also sees invalid indexes, which a failed concurrent build leaves behind on PostgreSQL
      assertThat(underTest.indexExists(connection, "test_browse_node", PARENT_DISPLAY.name("test"))).isFalse();

      underTest.runStatement(connection, "DELETE FROM test_browse_node WHERE request_path = '/b'");
      underTest.migrate(connection);

      assertThat(existing(connection, all())).containsExactlyInAnyOrderElementsOf(all());
    }
  }

  @DatabaseTest
  void ignoresFormatsWithoutTables() throws Exception {
    try (Connection connection = openConnection()) {
      new FormatIndexesRepeatableMigrationStep(List.of(format("absent"))).migrate(connection);
    }
  }

  @DatabaseTest
  void reRunsWhenTheFormatSetChanges() {
    Integer one = new FormatIndexesRepeatableMigrationStep(List.of(format("raw"))).getChecksum();
    Integer two = new FormatIndexesRepeatableMigrationStep(List.of(format("raw"), format("pypi"))).getChecksum();
    Integer reordered = new FormatIndexesRepeatableMigrationStep(List.of(format("pypi"), format("raw"))).getChecksum();

    assertThat(two).isNotEqualTo(one).isEqualTo(reordered);
  }

  private Connection openConnection() throws Exception {
    Connection connection = sessionRule.openConnection(DEFAULT_DATASTORE_NAME);
    connection.setAutoCommit(true);
    return connection;
  }

  private static List<Index> all() {
    return Stream.concat(INDEXES.stream(), Stream.of(RETAIN_INDEX, MARKER))
        .toList();
  }

  private List<Index> existing(final Connection connection, final List<Index> indexes) throws Exception {
    List<Index> existing = new ArrayList<>();
    for (Index index : indexes) {
      if (underTest.validIndexExists(connection, "test", index)) {
        existing.add(index);
      }
    }
    return existing;
  }

  private int createRepository() {
    ContentRepositoryData repository = new ContentRepositoryData();
    repository.setConfigRepositoryId(new EntityUUID(UUID.randomUUID()));
    repository.setAttributes(new NestedAttributesMap("attributes", new HashMap<>(Map.of())));
    try (DataSession<?> session = sessionRule.openSession(DEFAULT_DATASTORE_NAME)) {
      session.access(TestContentRepositoryDAO.class).createContentRepository(repository);
      session.getTransaction().commit();
    }
    return repository.contentRepositoryId();
  }

  private static void insertBrowseNode(final Connection connection, final int repositoryId, final String path)
      throws Exception
  {
    try (PreparedStatement statement = connection.prepareStatement(
        "INSERT INTO test_browse_node (repository_id, parent_id, display_name, request_path) VALUES (?, 1, 'dup', ?)")) {
      statement.setInt(1, repositoryId);
      statement.setString(2, path);
      statement.executeUpdate();
    }
  }

  private static Format format(final String value) {
    Format format = mock(Format.class);
    when(format.getValue()).thenReturn(value);
    return format;
  }
}
