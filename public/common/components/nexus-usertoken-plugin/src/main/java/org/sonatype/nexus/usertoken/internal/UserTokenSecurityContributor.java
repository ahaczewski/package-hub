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

import org.sonatype.nexus.security.config.MemorySecurityConfiguration;
import org.sonatype.nexus.security.config.SecurityConfiguration;
import org.sonatype.nexus.security.config.SecurityContributor;
import org.sonatype.nexus.security.config.SecurityContributorSupport;

import org.springframework.stereotype.Component;

/**
 * Privileges for user tokens. {@code nx-usertoken-current} lets users read, create and reset their own token.
 */
@Component
public class UserTokenSecurityContributor
    extends SecurityContributorSupport
    implements SecurityContributor
{
  @Override
  public SecurityConfiguration getContribution() {
    MemorySecurityConfiguration config = new MemorySecurityConfiguration();
    config.addPrivilege(createApplicationPrivilege("nx-usertoken-current",
        "Read, create and reset the user's own user token", "usertoken-current", "read,delete"));
    config.addPrivilege(createApplicationPrivilege("nx-usertoken-settings-read",
        "Read the user token settings", "usertoken-settings", "read"));
    config.addPrivilege(createApplicationPrivilege("nx-usertoken-settings-update",
        "Change the user token settings", "usertoken-settings", "read,update"));
    config.addPrivilege(createApplicationPrivilege("nx-usertoken-users-delete",
        "Reset the user tokens of other users", "usertoken-users", "delete"));
    return config;
  }
}
