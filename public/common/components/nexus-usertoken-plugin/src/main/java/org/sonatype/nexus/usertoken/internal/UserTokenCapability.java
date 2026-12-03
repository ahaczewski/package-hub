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
package org.sonatype.nexus.usertoken.internal;

import java.util.Map;

import org.sonatype.nexus.capability.CapabilitySupport;
import org.sonatype.nexus.common.app.ManagedLifecycleManager;
import org.sonatype.nexus.security.realm.RealmManager;
import org.sonatype.nexus.usertoken.internal.UserTokenCapabilityDescriptor.Configuration;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Applies the user token settings while enabled, and keeps the user token realm active alongside.
 */
@Component(UserTokenCapabilityDescriptor.TYPE_ID)
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class UserTokenCapability
    extends CapabilitySupport<Configuration>
{
  private final UserTokenService userTokens;

  private final RealmManager realmManager;

  @Autowired
  public UserTokenCapability(final UserTokenService userTokens, final RealmManager realmManager) {
    this.userTokens = requireNonNull(userTokens);
    this.realmManager = requireNonNull(realmManager);
  }

  @Override
  protected Configuration createConfig(final Map<String, String> properties) {
    return new Configuration(properties);
  }

  /**
   * Applies changed settings in place: passivating during the update would turn tokens off for a moment.
   */
  @Override
  protected void onUpdate(final Configuration config) {
    if (context().isActive()) {
      userTokens.setSettings(config.toSettings(true));
    }
  }

  @Override
  protected void onActivate(final Configuration config) {
    userTokens.setSettings(config.toSettings(true));
    if (!realmManager.isRealmEnabled(UserTokenRealm.NAME)) {
      realmManager.enableRealm(UserTokenRealm.NAME);
    }
  }

  @Override
  protected void onPassivate(final Configuration config) {
    userTokens.setSettings(config.toSettings(false));
    if (ManagedLifecycleManager.isShuttingDown()) {
      return;
    }
    try {
      realmManager.disableRealm(UserTokenRealm.NAME);
    }
    catch (RuntimeException e) {
      log.warn("Failed to disable the user token realm", e);
    }
  }
}
