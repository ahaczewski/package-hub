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
package org.sonatype.nexus.ldap.internal.persist;

import java.util.List;
import java.util.Optional;

import org.sonatype.nexus.datastore.api.DataAccess;

import org.apache.ibatis.annotations.Param;

/**
 * Persists {@link LdapServer} definitions in the {@code ldap_server} table.
 */
public interface LdapServerDAO
    extends DataAccess
{
  /**
   * All servers, in authentication order.
   */
  List<LdapServer> browse();

  Optional<LdapServer> read(String name);

  void create(LdapServer server);

  boolean update(LdapServer server);

  boolean delete(String name);

  void updateOrder(@Param("name") String name, @Param("order") int order);
}
