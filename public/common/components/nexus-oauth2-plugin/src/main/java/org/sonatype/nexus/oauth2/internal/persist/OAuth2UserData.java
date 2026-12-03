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

import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Collectors;

import javax.annotation.Nullable;

/**
 * A user who signed in through the identity provider, as of their last sign-in. Kept so that the user, and the roles
 * their groups map to, are known when they authenticate with a user token instead.
 */
public class OAuth2UserData
{
  private String userId;

  private String firstName;

  private String lastName;

  private String email;

  // newline separated: group names cannot contain line breaks
  private String groups = "";

  private OffsetDateTime lastLogin;

  public String getUserId() {
    return userId;
  }

  public void setUserId(final String userId) {
    this.userId = userId;
  }

  @Nullable
  public String getFirstName() {
    return firstName;
  }

  public void setFirstName(@Nullable final String firstName) {
    this.firstName = firstName;
  }

  @Nullable
  public String getLastName() {
    return lastName;
  }

  public void setLastName(@Nullable final String lastName) {
    this.lastName = lastName;
  }

  @Nullable
  public String getEmail() {
    return email;
  }

  public void setEmail(@Nullable final String email) {
    this.email = email;
  }

  public String getGroups() {
    return groups;
  }

  public void setGroups(@Nullable final String groups) {
    this.groups = groups == null ? "" : groups;
  }

  public Set<String> getGroupSet() {
    return Arrays.stream(groups.split("\n"))
        .filter(group -> !group.isEmpty())
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  public void setGroupSet(final Collection<String> groupSet) {
    this.groups = groupSet.stream()
        .filter(group -> group != null && !group.isBlank() && group.indexOf('\n') < 0 && group.indexOf('\r') < 0)
        .distinct()
        .collect(Collectors.joining("\n"));
  }

  public OffsetDateTime getLastLogin() {
    return lastLogin;
  }

  public void setLastLogin(final OffsetDateTime lastLogin) {
    this.lastLogin = lastLogin;
  }
}
