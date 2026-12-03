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
package org.sonatype.nexus.oauth2.internal.persist;

import java.util.List;
import java.util.Optional;

import org.sonatype.nexus.datastore.api.DataAccess;

import org.apache.ibatis.annotations.Param;

/**
 * {@link OAuth2UserData} access.
 */
public interface OAuth2UserDAO
    extends DataAccess
{
  List<OAuth2UserData> browse(@Param("limit") int limit);

  List<OAuth2UserData> search(@Param("userId") String userId, @Param("limit") int limit);

  Optional<OAuth2UserData> read(String userId);

  void create(OAuth2UserData user);

  boolean update(OAuth2UserData user);

  /**
   * The {@code groups} column of every user.
   */
  List<String> browseGroups();
}
