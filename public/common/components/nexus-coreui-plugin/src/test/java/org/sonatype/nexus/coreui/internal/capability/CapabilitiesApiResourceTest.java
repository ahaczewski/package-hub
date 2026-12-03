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
package org.sonatype.nexus.coreui.internal.capability;

import java.util.List;
import java.util.Map;

import org.sonatype.nexus.capability.CapabilityNotFoundException;
import org.sonatype.nexus.coreui.internal.capability.CapabilitiesApiResource.CapabilityRequestXO;
import org.sonatype.nexus.rest.WebApplicationMessageException;
import org.sonatype.nexus.testcommon.extensions.AuthenticationExtension;
import org.sonatype.nexus.testcommon.extensions.AuthenticationExtension.WithUser;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.sonatype.nexus.capability.CapabilityIdentity.capabilityIdentity;

@ExtendWith(MockitoExtension.class)
@ExtendWith(AuthenticationExtension.class)
@WithUser
class CapabilitiesApiResourceTest
{
  @Mock
  private CapabilityComponent capabilities;

  private CapabilitiesApiResource underTest;

  @BeforeEach
  void setUp() {
    underTest = new CapabilitiesApiResource(capabilities);
  }

  @Test
  void listsCapabilities() {
    when(capabilities.read()).thenReturn(List.of(), List.of(capability("1", "audit"), capability("2", "webhook")));

    assertTrue(underTest.list().isEmpty());
    assertEquals(List.of("audit", "webhook"), underTest.list().stream().map(c -> c.type()).toList());
  }

  @Test
  void getsOneCapability() {
    when(capabilities.read()).thenReturn(List.of(capability("1", "audit"), capability("2", "webhook")));

    assertEquals("webhook", underTest.get("2").type());
    assertStatus(404, () -> underTest.get("3"));
  }

  @Test
  void updatesTheCapabilityNamedInThePath() {
    when(capabilities.update(any())).thenReturn(capability("2", "webhook"));

    underTest.update("2", new CapabilityRequestXO("webhook", false, "note", Map.of("url", "http://a")));

    ArgumentCaptor<CapabilityXO> updated = ArgumentCaptor.forClass(CapabilityXO.class);
    verify(capabilities).update(updated.capture());
    assertEquals("2", updated.getValue().getId());
    assertEquals("webhook", updated.getValue().getTypeId());
    assertEquals(false, updated.getValue().getEnabled());
    assertEquals(Map.of("url", "http://a"), updated.getValue().getProperties());
  }

  @Test
  void reportsUnknownAndUndeletableCapabilities() {
    CapabilityNotFoundException missing = new CapabilityNotFoundException(capabilityIdentity("3"));
    when(capabilities.update(any())).thenThrow(missing);
    doThrow(missing).when(capabilities).remove("3");
    doThrow(new IllegalArgumentException("Cannot delete system capability")).when(capabilities).remove("1");

    assertStatus(404, () -> underTest.update("3", new CapabilityRequestXO("audit", true, null, null)));
    assertStatus(404, () -> underTest.delete("3"));
    assertStatus(400, () -> underTest.delete("1"));
  }

  private static void assertStatus(final int status, final Executable call) {
    assertEquals(status, assertThrows(WebApplicationMessageException.class, call).getResponse().getStatus());
  }

  private static CapabilityXO capability(final String id, final String type) {
    CapabilityXO capability = new CapabilityXO();
    capability.setId(id);
    capability.setTypeId(type);
    return capability;
  }
}
