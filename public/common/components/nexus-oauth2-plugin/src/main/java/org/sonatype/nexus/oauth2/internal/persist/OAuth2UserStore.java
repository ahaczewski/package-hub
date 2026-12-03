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
import java.util.Set;
import java.util.TreeSet;

import org.sonatype.nexus.datastore.ConfigStoreSupport;
import org.sonatype.nexus.datastore.api.DataSessionSupplier;
import org.sonatype.nexus.transaction.Transactional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Users who signed in through the identity provider.
 */
@Component
public class OAuth2UserStore
    extends ConfigStoreSupport<OAuth2UserDAO>
{
  @Autowired
  public OAuth2UserStore(final DataSessionSupplier sessionSupplier) {
    super(sessionSupplier);
  }

  @Transactional
  public List<OAuth2UserData> browse(final int limit) {
    return dao().browse(limit);
  }

  @Transactional
  public List<OAuth2UserData> search(final String userId, final int limit) {
    return dao().search(userId, limit);
  }

  @Transactional
  public Optional<OAuth2UserData> read(final String userId) {
    return dao().read(userId);
  }

  @Transactional
  public void save(final OAuth2UserData user) {
    if (!dao().update(user)) {
      dao().create(user);
    }
  }

  @Transactional
  public Set<String> groups() {
    Set<String> groups = new TreeSet<>();
    for (String column : dao().browseGroups()) {
      OAuth2UserData user = new OAuth2UserData();
      user.setGroups(column);
      groups.addAll(user.getGroupSet());
    }
    return groups;
  }
}
