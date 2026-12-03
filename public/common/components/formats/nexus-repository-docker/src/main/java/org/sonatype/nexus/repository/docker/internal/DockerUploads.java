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
package org.sonatype.nexus.repository.docker.internal;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.sonatype.nexus.bootstrap.entrypoint.configuration.ApplicationDirectories;

import com.google.common.hash.Hashing;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Keeps blob uploads in progress as files under {@code $data-dir/tmp/docker-uploads/<repository>/} until the client
 * completes them. An upload belongs to the image it was started for and is found only through that image.
 */
@Component
public class DockerUploads
{
  private static final Logger log = LoggerFactory.getLogger(DockerUploads.class);

  private final Path root;

  @Autowired
  public DockerUploads(final ApplicationDirectories directories) {
    this.root = directories.getTemporaryDirectory().toPath().resolve("docker-uploads");
  }

  public String start(final String repository, final String image) throws IOException {
    String uuid = UUID.randomUUID().toString();
    Path file = file(repository, image, uuid);
    Files.createDirectories(file.getParent());
    Files.createFile(file);
    return uuid;
  }

  /**
   * Returns the upload file, if the upload exists.
   */
  public Optional<Path> find(final String repository, final String image, final String uuid) {
    Path file = file(repository, image, uuid);
    return Files.isRegularFile(file) ? Optional.of(file) : Optional.empty();
  }

  public long append(final Path file, final InputStream in) throws IOException {
    try (OutputStream out = Files.newOutputStream(file, StandardOpenOption.APPEND)) {
      in.transferTo(out);
    }
    return Files.size(file);
  }

  public void delete(final String repository, final String image, final String uuid) throws IOException {
    Files.deleteIfExists(file(repository, image, uuid));
  }

  /**
   * Drops whatever was appended past {@code size}, undoing a rejected chunk.
   */
  public void truncate(final Path file, final long size) throws IOException {
    try (FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE)) {
      channel.truncate(size);
    }
  }

  /**
   * Deletes uploads of the repository left untouched for longer than {@code age}; returns how many.
   */
  public int purge(final String repository, final Duration age) throws IOException {
    Path dir = root.resolve(repository);
    if (!Files.isDirectory(dir)) {
      return 0;
    }
    FileTime cutoff = FileTime.from(Instant.now().minus(age));
    int deleted = 0;
    try (DirectoryStream<Path> uploads = Files.newDirectoryStream(dir)) {
      for (Path upload : uploads) {
        if (Files.getLastModifiedTime(upload).compareTo(cutoff) < 0 && Files.deleteIfExists(upload)) {
          deleted++;
        }
      }
    }
    log.debug("Deleted {} incomplete uploads of {}", deleted, repository);
    return deleted;
  }

  private Path file(final String repository, final String image, final String uuid) {
    return root.resolve(repository).resolve(uuid + "-" + Hashing.sha256().hashString(image, UTF_8).toString()
        .substring(0, 16));
  }
}
