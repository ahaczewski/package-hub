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
package org.sonatype.nexus.repository.pypi.datastore.internal.store;

import java.util.List;

import org.sonatype.nexus.repository.content.store.ComponentDAO;

import org.apache.ibatis.annotations.Param;

/**
 * @since 3.29
 */
public interface PypiComponentDAO
    extends ComponentDAO
{
  /**
   * Returns the sorted names of the projects in the repository with at least one asset of the given kind.
   */
  List<String> browseProjectNames(
      @Param("repositoryId") int repositoryId,
      @Param("kind") String kind,
      @Param(TRASH_AVAILABLE) boolean trashAvailable);
}
