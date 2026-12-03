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
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.sonatype.nexus.repository.Format;
import org.sonatype.nexus.upgrade.datastore.RepeatableDatabaseMigrationStep;

import com.google.common.annotations.VisibleForTesting;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Gives the content tables of a format added to an existing installation the indexes the versioned index migrations
 * gave every format present when they ran.
 *
 * Content table schemas create no indexes (NEXUS-49154), and the versioned steps run once, so a format installed
 * later would keep unindexed tables. This step runs again whenever the set of formats changes. Formats the versioned
 * steps already indexed, recognized by {@link #MARKER}, are left alone: their remaining indexes are built by
 * background tasks or were dropped on purpose. A new format gets the full set, task-built indexes included, since no
 * task will build them for it. The marker is created last, so a format whose indexes could not all be built is
 * retried on the next run.
 */
@Component
public class FormatIndexesRepeatableMigrationStep
    implements RepeatableDatabaseMigrationStep
{
  private static final Logger log = LoggerFactory.getLogger(FormatIndexesRepeatableMigrationStep.class);

  /**
   * Bump when the indexes change, so databases with an unchanged format set get them.
   */
  private static final int LOGIC_VERSION = 2;

  /**
   * Table suffix, index name prefix and suffix, and columns, mirroring the steps and tasks that introduced each index.
   */
  static final List<Index> INDEXES = List.of(
      new Index("asset", "idx", "asset_component", "component_id"),
      new Index("asset", "idx", "asset_blob", "asset_blob_id"),
      new Index("asset", "idx", "asset_last_downloaded", "last_downloaded"),
      new Index("asset", "idx", "asset_path", "path"),
      new Index("asset_blob", "idx", "asset_blob_added_to_repository", "added_to_repository"),
      new Index("asset_blob", "idx", "asset_blob_created", "blob_created"),
      new Index("asset_blob", "idx", "asset_blob_blob_created_asset_id", "blob_created DESC, asset_blob_id ASC"),
      new Index("component", "idx", "component_kind", "kind"),
      new Index("component", "idx", "normalized_version", "normalized_version"),
      new Index("component", "idx", "component_repository_component_id", "repository_id, name, component_id"),
      new Index("component", "idx", "component_coordinates", "repository_id, namespace, name, version"),
      new Index("browse_node", "idx", "browse_node_parent_id", "parent_id"),
      new Index("browse_node", "idx", "browse_node_asset_id", "asset_id"),
      new Index("browse_node", "idx", "browse_node_component_id", "component_id"),
      new Index("browse_node", "uk", "browse_node_parent_display", "repository_id, parent_id, display_name"));

  static final Index RETAIN_INDEX =
      new Index("component", "idx", "component_retain", "repository_id, namespace, name, normalized_version DESC");

  /**
   * Built by the first versioned index step, so its presence means the format's indexes are taken care of.
   */
  static final Index MARKER = new Index("asset", "idx", "asset_kind", "kind");

  private final List<Format> formats;

  private final Set<String> retainFormats;

  @Autowired
  public FormatIndexesRepeatableMigrationStep(final List<Format> formats) {
    this(formats, RetainNCompositeIndexMigrationStep_2_144.RETAIN_FORMATS);
  }

  @VisibleForTesting
  FormatIndexesRepeatableMigrationStep(final List<Format> formats, final Set<String> retainFormats) {
    this.formats = formats;
    this.retainFormats = retainFormats;
  }

  @Override
  public Integer getChecksum() {
    int formatsHash = Arrays.hashCode(formats.stream()
        .map(Format::getValue)
        .sorted()
        .toArray());
    return Objects.hash(LOGIC_VERSION, formatsHash);
  }

  @Override
  public boolean canExecuteInTransaction() {
    return false; // CREATE INDEX CONCURRENTLY on PostgreSQL
  }

  @Override
  public void migrate(final Connection connection) throws Exception {
    for (Format format : formats) {
      String name = format.getValue();
      if (!isSafeIdentifier(name)) {
        log.warn("Skipping indexes of format with unsafe name: {}", name);
        continue;
      }
      if (!tableExists(connection, table(name, MARKER)) || validIndexExists(connection, name, MARKER)) {
        continue;
      }
      boolean complete = true;
      for (Index index : INDEXES) {
        complete &= ensureIndex(connection, name, index);
      }
      if (retainFormats.contains(name)) {
        complete &= ensureIndex(connection, name, RETAIN_INDEX);
      }
      if (complete) {
        ensureIndex(connection, name, MARKER);
      }
    }
  }

  /**
   * Creates the index unless a valid one exists. A failure is logged rather than thrown: a missing index makes
   * queries slow, while failing the migration would keep the whole instance from starting.
   */
  private boolean ensureIndex(final Connection connection, final String format, final Index index) throws SQLException {
    String tableName = table(format, index);
    String indexName = index.name(format);
    if (!tableExists(connection, tableName) || validIndexExists(connection, format, index)) {
      return true;
    }
    boolean postgresql = isPostgresql(connection);
    try {
      log.info("Creating missing index {} on {}", indexName, tableName);
      if (postgresql) {
        // a build that failed earlier leaves an invalid index behind, which IF NOT EXISTS would keep
        runStatement(connection, "DROP INDEX CONCURRENTLY IF EXISTS " + indexName);
      }
      runStatement(connection, String.format("CREATE %sINDEX %sIF NOT EXISTS %s ON %s (%s)",
          "uk".equals(index.prefix()) ? "UNIQUE " : "", postgresql ? "CONCURRENTLY " : "", indexName, tableName,
          index.columns()));
      return true;
    }
    catch (SQLException e) {
      log.warn("Could not create index {} on {}, queries using it stay slow until it exists: {}", indexName,
          tableName, e.getMessage());
      if (postgresql) {
        try {
          runStatement(connection, "DROP INDEX CONCURRENTLY IF EXISTS " + indexName);
        }
        catch (SQLException dropFailure) {
          log.warn("Could not drop invalid index {}: {}", indexName, dropFailure.getMessage());
        }
      }
      return false;
    }
  }

  @VisibleForTesting
  boolean validIndexExists(final Connection connection, final String format, final Index index) throws SQLException {
    if (!isPostgresql(connection)) {
      return indexExists(connection, table(format, index), index.name(format));
    }
    try (PreparedStatement statement = connection.prepareStatement(
        "SELECT 1 FROM pg_index i JOIN pg_class ic ON ic.oid = i.indexrelid"
            + " WHERE i.indrelid = to_regclass(?) AND UPPER(ic.relname) = ? AND i.indisvalid")) {
      statement.setString(1, table(format, index));
      statement.setString(2, index.name(format).toUpperCase());
      try (ResultSet resultSet = statement.executeQuery()) {
        return resultSet.next();
      }
    }
  }

  private static String table(final String format, final Index index) {
    return format + "_" + index.table();
  }

  record Index(String table, String prefix, String suffix, String columns)
  {
    String name(final String format) {
      return prefix + "_" + format + "_" + suffix;
    }
  }
}
