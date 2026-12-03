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

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The identity provider settings. The same shape is the REST payload, where {@link #clientSecret} carries the secret
 * (or the password placeholder when unchanged); when stored, {@link #clientSecret} is the id of the encrypted secret.
 */
public class OAuth2Settings
{
  public String clientId = "";

  public String clientSecret = "";

  /**
   * The provider's issuer identifier, exactly as its ID tokens carry it in {@code iss}.
   */
  public String issuer = "";

  public String idpAuthorizationUrl = "";

  public String idpLogoutUrl = "";

  public String idpTokenUrl = "";

  public String idpJwksUrl = "";

  public String idpJwsAlgorithm = "";

  public String idpJwks = "";

  public String usernameClaim = "sub";

  public String firstNameClaim = "";

  public String lastNameClaim = "";

  public String emailClaim = "";

  public String groupsClaim = "";

  public Map<String, String> exactMatchClaims = new LinkedHashMap<>();

  public Map<String, String> authorizationCustomParams = new LinkedHashMap<>();

  public Map<String, String> tokenRequestCustomParams = new LinkedHashMap<>();

  public boolean useTrustStore;

  OAuth2Settings copy() {
    OAuth2Settings copy = new OAuth2Settings();
    copy.clientId = clientId;
    copy.clientSecret = clientSecret;
    copy.issuer = issuer;
    copy.idpAuthorizationUrl = idpAuthorizationUrl;
    copy.idpLogoutUrl = idpLogoutUrl;
    copy.idpTokenUrl = idpTokenUrl;
    copy.idpJwksUrl = idpJwksUrl;
    copy.idpJwsAlgorithm = idpJwsAlgorithm;
    copy.idpJwks = idpJwks;
    copy.usernameClaim = usernameClaim;
    copy.firstNameClaim = firstNameClaim;
    copy.lastNameClaim = lastNameClaim;
    copy.emailClaim = emailClaim;
    copy.groupsClaim = groupsClaim;
    copy.exactMatchClaims = new LinkedHashMap<>(nonNull(exactMatchClaims));
    copy.authorizationCustomParams = new LinkedHashMap<>(nonNull(authorizationCustomParams));
    copy.tokenRequestCustomParams = new LinkedHashMap<>(nonNull(tokenRequestCustomParams));
    copy.useTrustStore = useTrustStore;
    return copy;
  }

  private static Map<String, String> nonNull(final Map<String, String> map) {
    return map == null ? Map.of() : map;
  }
}
