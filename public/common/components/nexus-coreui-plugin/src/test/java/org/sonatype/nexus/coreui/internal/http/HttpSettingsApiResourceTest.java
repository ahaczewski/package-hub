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
package org.sonatype.nexus.coreui.internal.http;

import java.util.List;
import java.util.Set;

import org.sonatype.nexus.coreui.HttpSettingsComponent;
import org.sonatype.nexus.coreui.HttpSettingsXO;
import org.sonatype.nexus.coreui.internal.http.HttpSettingsApiResource.AuthXO;
import org.sonatype.nexus.coreui.internal.http.HttpSettingsApiResource.ProxyXO;
import org.sonatype.nexus.coreui.internal.http.HttpSettingsApiResource.SettingsXO;
import org.sonatype.nexus.rest.WebApplicationMessageException;
import org.sonatype.nexus.testcommon.extensions.AuthenticationExtension;
import org.sonatype.nexus.testcommon.extensions.AuthenticationExtension.WithUser;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@ExtendWith(AuthenticationExtension.class)
@WithUser
class HttpSettingsApiResourceTest
{
  @Mock
  private HttpSettingsComponent settings;

  @Test
  void readsUnconfiguredSettings() {
    when(settings.read()).thenReturn(new HttpSettingsXO());

    SettingsXO result = new HttpSettingsApiResource(settings).get();

    assertFalse(result.httpProxy().enabled());
    assertFalse(result.httpsProxy().authInfo().enabled());
    assertEquals(Set.of(), result.nonProxyHosts());
  }

  @Test
  void emptyFieldsOfTheFormAreNotSettings() {
    AuthXO auth = new AuthXO(true, "user", "secret", "", "");
    AuthXO noAuth = new AuthXO(false, "", "", "", "");

    HttpSettingsXO saved = update(new SettingsXO("", null, null, new ProxyXO(true, "proxy", 3128, auth),
        new ProxyXO(false, "", null, noAuth), Set.of()));

    assertTrue(saved.getHttpEnabled());
    assertEquals("user", saved.getHttpAuthUsername());
    assertNull(saved.getHttpAuthNtlmHost());
    assertNull(saved.getHttpAuthNtlmDomain());
    assertFalse(saved.getHttpsEnabled());
    assertNull(saved.getHttpsHost());
    assertFalse(saved.getHttpsAuthEnabled());
    assertNull(saved.getNonProxyHosts());
  }

  @Test
  void proxiesCanBeLeftOut() {
    HttpSettingsXO saved = update(new SettingsXO(null, 20, 2, null, null, null));

    assertEquals(20, saved.getTimeout());
    assertFalse(saved.getHttpEnabled());
    assertFalse(saved.getHttpsAuthEnabled());
  }

  @Test
  void enabledProxyNeedsHostAndPort() {
    HttpSettingsApiResource underTest = new HttpSettingsApiResource(settings);
    for (ProxyXO proxy : List.of(new ProxyXO(true, "proxy", null, null), new ProxyXO(true, "", 3128, null))) {
      assertThrows(WebApplicationMessageException.class,
          () -> underTest.update(new SettingsXO(null, null, null, null, proxy, null)));
    }
    verifyNoInteractions(settings);
  }

  private HttpSettingsXO update(final SettingsXO request) {
    new HttpSettingsApiResource(settings).update(request);
    ArgumentCaptor<HttpSettingsXO> saved = ArgumentCaptor.forClass(HttpSettingsXO.class);
    verify(settings).update(saved.capture());
    return saved.getValue();
  }
}
