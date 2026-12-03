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

import javax.annotation.Nullable;

import org.sonatype.nexus.repository.view.payloads.TempBlobPartPayload;

import static java.util.Objects.requireNonNull;

/**
 * An uploaded Python distribution file, its metadata attributes and its optional GPG signature.
 *
 * @since 3.19
 */
public record SignablePyPiPackage(
    TempBlobPartPayload wheelPayload,
    Map<String, String> attributes,
    @Nullable TempBlobPartPayload gpgSignature)
    implements AutoCloseable
{
  public SignablePyPiPackage {
    requireNonNull(wheelPayload);
    requireNonNull(attributes);
  }

  /**
   * Deletes the temporary blobs of the uploaded files.
   */
  @Override
  public void close() {
    wheelPayload.getTempBlob().close();
    if (gpgSignature != null) {
      gpgSignature.getTempBlob().close();
    }
  }
}
