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
package org.sonatype.nexus.oauth2.internal;

import java.util.Map;

import org.sonatype.nexus.rapture.StateContributor;
import org.sonatype.nexus.security.realm.RealmManager;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Tells the UIs that OAuth 2.0 can be configured, and whether the sign-in button should show.
 */
@Component
public class OAuth2StateContributor
    implements StateContributor
{
  private final RealmManager realmManager;

  private final OAuth2ConfigurationManager configuration;

  @Autowired
  public OAuth2StateContributor(final RealmManager realmManager, final OAuth2ConfigurationManager configuration) {
    this.realmManager = requireNonNull(realmManager);
    this.configuration = requireNonNull(configuration);
  }

  @Override
  public Map<String, Object> getState() {
    return Map.of(
        "oauth2Available", true,
        "oauth2Enabled", realmManager.isRealmEnabled(OAuth2Realm.NAME) && configuration.isConfigured());
  }
}
