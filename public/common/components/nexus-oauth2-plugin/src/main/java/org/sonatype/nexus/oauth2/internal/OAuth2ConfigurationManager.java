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

import java.net.URI;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import javax.annotation.Nullable;

import org.sonatype.nexus.crypto.secrets.Secret;
import org.sonatype.nexus.crypto.secrets.SecretsService;
import org.sonatype.nexus.kv.GlobalKeyValueStore;
import org.sonatype.nexus.rapture.PasswordPlaceholder;
import org.sonatype.nexus.security.UserIdHelper;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Stores the identity provider settings, with the client secret encrypted.
 */
@Component
public class OAuth2ConfigurationManager
{
  static final String KEY = "oauth2.configuration";

  static final String SECRET_PURPOSE = "oauth2";

  static final String DEFAULT_ALGORITHM = "RS256";

  private static final Logger log = LoggerFactory.getLogger(OAuth2ConfigurationManager.class);

  private final GlobalKeyValueStore kv;

  private final SecretsService secretsService;

  private volatile Optional<OAuth2Settings> cached;

  @Autowired
  public OAuth2ConfigurationManager(final GlobalKeyValueStore kv, final SecretsService secretsService) {
    this.kv = requireNonNull(kv);
    this.secretsService = requireNonNull(secretsService);
  }

  /**
   * The stored settings, where {@code clientSecret} is a secret id; empty until configured.
   */
  public Optional<OAuth2Settings> get() {
    Optional<OAuth2Settings> settings = cached;
    if (settings == null) {
      settings = kv.get(KEY, OAuth2Settings.class);
      cached = settings;
    }
    return settings.map(OAuth2Settings::copy);
  }

  public boolean isConfigured() {
    return get().isPresent();
  }

  /**
   * The settings for the API: the client secret is replaced by the password placeholder.
   */
  public OAuth2Settings forApi() {
    OAuth2Settings settings = get().orElseGet(OAuth2Settings::new);
    settings.clientSecret = PasswordPlaceholder.get(settings.clientSecret.isEmpty() ? null : settings.clientSecret);
    if (settings.clientSecret == null) {
      settings.clientSecret = "";
    }
    return settings;
  }

  public char[] clientSecret(final OAuth2Settings settings) {
    return secretsService.from(settings.clientSecret).decrypt();
  }

  /**
   * Validates and stores the settings. A {@code clientSecret} equal to the password placeholder keeps the stored one.
   *
   * @throws IllegalArgumentException listing what is invalid
   */
  public synchronized void save(final OAuth2Settings incoming) {
    OAuth2Settings settings = normalize(requireNonNull(incoming));
    Optional<OAuth2Settings> existing = get();
    boolean keepSecret = PasswordPlaceholder.is(settings.clientSecret) && existing.isPresent();
    validate(settings, keepSecret);

    Secret newSecret = null;
    if (keepSecret) {
      settings.clientSecret = existing.get().clientSecret;
    }
    else {
      newSecret = secretsService.encrypt(SECRET_PURPOSE, settings.clientSecret.toCharArray(), UserIdHelper.get());
      settings.clientSecret = newSecret.getId();
    }
    try {
      kv.setString(KEY, (Object) settings);
    }
    catch (RuntimeException e) {
      if (newSecret != null) {
        secretsService.remove(newSecret);
      }
      throw e;
    }
    cached = Optional.of(settings.copy());
    if (newSecret != null) {
      existing.ifPresent(previous -> removeSecret(previous.clientSecret));
    }
  }

  private void removeSecret(final String secretId) {
    try {
      secretsService.remove(secretsService.from(secretId));
    }
    catch (RuntimeException e) {
      log.warn("Failed to remove the replaced OAuth 2.0 client secret", e);
    }
  }

  private static OAuth2Settings normalize(final OAuth2Settings incoming) {
    OAuth2Settings settings = incoming.copy();
    settings.clientId = trim(settings.clientId);
    settings.clientSecret = settings.clientSecret == null ? "" : settings.clientSecret;
    settings.issuer = trim(settings.issuer);
    settings.idpAuthorizationUrl = trim(settings.idpAuthorizationUrl);
    settings.idpLogoutUrl = trim(settings.idpLogoutUrl);
    settings.idpTokenUrl = trim(settings.idpTokenUrl);
    settings.idpJwksUrl = trim(settings.idpJwksUrl);
    settings.idpJwsAlgorithm = trim(settings.idpJwsAlgorithm).isEmpty() ? DEFAULT_ALGORITHM
        : trim(settings.idpJwsAlgorithm);
    settings.idpJwks = trim(settings.idpJwks);
    settings.usernameClaim = trim(settings.usernameClaim);
    settings.firstNameClaim = trim(settings.firstNameClaim);
    settings.lastNameClaim = trim(settings.lastNameClaim);
    settings.emailClaim = trim(settings.emailClaim);
    settings.groupsClaim = trim(settings.groupsClaim);
    return settings;
  }

  private static void validate(final OAuth2Settings settings, final boolean keepSecret) {
    List<String> errors = new ArrayList<>();
    if (settings.clientId.isEmpty()) {
      errors.add("Client ID is required");
    }
    if (!keepSecret && (settings.clientSecret.isEmpty() || PasswordPlaceholder.is(settings.clientSecret))) {
      errors.add("Client Secret is required");
    }
    requireUrl(errors, "Issuer", settings.issuer, true);
    requireUrl(errors, "Authorization URL", settings.idpAuthorizationUrl, true);
    requireUrl(errors, "Token URL", settings.idpTokenUrl, true);
    requireUrl(errors, "Logout URL", settings.idpLogoutUrl, false);
    requireUrl(errors, "JSON Web Key URL", settings.idpJwksUrl, false);
    if (settings.idpJwksUrl.isEmpty() && settings.idpJwks.isEmpty()) {
      errors.add("Either a JSON Web Key URL or JSON Web Keys are required");
    }
    if (!settings.idpJwks.isEmpty()) {
      try {
        JWKSet.parse(settings.idpJwks);
      }
      catch (ParseException e) {
        errors.add("JSON Web Keys are not a valid JWK set: " + e.getMessage());
      }
    }
    JWSAlgorithm algorithm = JWSAlgorithm.parse(settings.idpJwsAlgorithm);
    if (!JWSAlgorithm.Family.RSA.contains(algorithm) && !JWSAlgorithm.Family.EC.contains(algorithm)
        && !JWSAlgorithm.Family.ED.contains(algorithm)) {
      errors.add("JWT Signature Algorithm must be an RSA, EC or EdDSA algorithm, such as RS256");
    }
    if (settings.usernameClaim.isEmpty()) {
      errors.add("Username Claim is required");
    }
    if (!errors.isEmpty()) {
      throw new IllegalArgumentException(String.join("; ", errors));
    }
  }

  private static void requireUrl(
      final List<String> errors,
      final String field,
      final String value,
      final boolean required)
  {
    if (value.isEmpty()) {
      if (required) {
        errors.add(field + " is required");
      }
      return;
    }
    try {
      URI uri = new URI(value);
      String scheme = uri.getScheme();
      if (uri.getHost() == null || !("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))) {
        errors.add(field + " must be an http or https URL");
      }
    }
    catch (Exception e) {
      errors.add(field + " must be an http or https URL");
    }
  }

  private static String trim(@Nullable final String value) {
    return value == null ? "" : value.trim();
  }
}
