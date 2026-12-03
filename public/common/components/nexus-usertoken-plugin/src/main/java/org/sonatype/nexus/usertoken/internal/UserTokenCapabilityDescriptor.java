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

import java.util.List;
import java.util.Map;

import org.sonatype.nexus.capability.CapabilityConfigurationSupport;
import org.sonatype.nexus.capability.CapabilityDescriptorSupport;
import org.sonatype.nexus.capability.CapabilityType;
import org.sonatype.nexus.common.upgrade.AvailabilityVersion;
import org.sonatype.nexus.formfields.FormField;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import static org.sonatype.nexus.capability.CapabilityType.capabilityType;

/**
 * Stores the user token settings. Its {@code usertoken} type being active is what the UIs check to offer token resets,
 * and it is managed through the user token settings page and API, not the Capabilities page.
 */
@AvailabilityVersion(from = "1.0")
@Component
@Qualifier(UserTokenCapabilityDescriptor.TYPE_ID)
public class UserTokenCapabilityDescriptor
    extends CapabilityDescriptorSupport<UserTokenCapabilityDescriptor.Configuration>
{
  public static final String TYPE_ID = "usertoken";

  public static final CapabilityType TYPE = capabilityType(TYPE_ID);

  static final String P_PROTECT_CONTENT = "protectContent";

  static final String P_EXPIRATION_ENABLED = "expirationEnabled";

  static final String P_EXPIRATION_DAYS = "expirationDays";

  public UserTokenCapabilityDescriptor() {
    setExposed(false);
    setHidden(true);
  }

  @Override
  public CapabilityType type() {
    return TYPE;
  }

  @Override
  public String name() {
    return "User Token";
  }

  @Override
  public boolean requiresSettingsUpdatePermission() {
    return true;
  }

  @Override
  public List<FormField> formFields() {
    return List.of();
  }

  @Override
  protected Configuration createConfig(final Map<String, String> properties) {
    return new Configuration(properties);
  }

  public static class Configuration
      extends CapabilityConfigurationSupport
  {
    private final boolean protectContent;

    private final boolean expirationEnabled;

    private final int expirationDays;

    public Configuration(final Map<String, String> properties) {
      protectContent = Boolean.parseBoolean(properties.get(P_PROTECT_CONTENT));
      expirationEnabled = Boolean.parseBoolean(properties.get(P_EXPIRATION_ENABLED));
      expirationDays = parseDays(properties.get(P_EXPIRATION_DAYS));
    }

    UserTokenService.Settings toSettings(final boolean enabled) {
      return new UserTokenService.Settings(enabled, protectContent, expirationEnabled, expirationDays);
    }

    static Map<String, String> toProperties(final UserTokenService.Settings settings) {
      return Map.of(
          P_PROTECT_CONTENT, String.valueOf(settings.protectContent()),
          P_EXPIRATION_ENABLED, String.valueOf(settings.expirationEnabled()),
          P_EXPIRATION_DAYS, String.valueOf(settings.expirationDays()));
    }

    private static int parseDays(final String value) {
      try {
        return value == null ? 30 : Integer.parseInt(value);
      }
      catch (NumberFormatException e) {
        return 30;
      }
    }
  }
}
