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

import org.sonatype.nexus.datastore.ConfigStoreSupport;
import org.sonatype.nexus.datastore.api.DataSessionSupplier;
import org.sonatype.nexus.transaction.Transactional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Transactional access to the persisted {@link LdapServer} definitions.
 */
@Component
public class LdapServerStore
    extends ConfigStoreSupport<LdapServerDAO>
{
  @Autowired
  public LdapServerStore(final DataSessionSupplier sessionSupplier) {
    super(sessionSupplier);
  }

  @Transactional
  public List<LdapServer> browse() {
    return dao().browse();
  }

  @Transactional
  public Optional<LdapServer> read(final String name) {
    return dao().read(name);
  }

  @Transactional
  public void create(final LdapServer server) {
    dao().create(server);
  }

  @Transactional
  public void update(final LdapServer server) {
    dao().update(server);
  }

  @Transactional
  public boolean delete(final String name) {
    return dao().delete(name);
  }

  /**
   * Assigns orders 0..n-1 following {@code names}.
   */
  @Transactional
  public void reorder(final List<String> names) {
    for (int i = 0; i < names.size(); i++) {
      dao().updateOrder(names.get(i), i);
    }
  }
}
