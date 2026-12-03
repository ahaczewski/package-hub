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

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.text.ParseException;
import java.util.Base64;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.sonatype.nexus.httpclient.HttpClientManager;
import org.sonatype.nexus.httpclient.SSLContextSelector;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import com.nimbusds.jose.proc.BadJOSEException;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.util.JSONObjectUtils;
import com.nimbusds.jose.util.Resource;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.proc.DefaultJWTClaimsVerifier;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import org.apache.http.HttpEntity;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.client.methods.HttpUriRequest;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.StringEntity;
import org.apache.http.impl.client.CloseableHttpClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * The OpenID Connect authorization code flow with PKCE against the configured identity provider: builds the
 * authorization request, redeems the code at the token endpoint and validates the returned ID token (signature by the
 * provider's keys with the configured algorithm, issuer, audience, expiry and nonce). Calls to the provider go through
 * the outbound HTTP settings (proxy, timeouts, user agent) that proxy repositories use.
 */
@Component
public class OidcClient
{
  static final String DEFAULT_SCOPE = "openid profile email";

  private static final int MAX_RESPONSE_BYTES = 1024 * 1024;

  private static final int MAX_CLOCK_SKEW_SECONDS = 60;

  private static final Set<String> RESERVED_PARAMS = Set.of("response_type", "client_id", "redirect_uri", "state",
      "nonce", "code_challenge", "code_challenge_method", "grant_type", "code", "code_verifier");

  private final SecureRandom random = new SecureRandom();

  private final HttpClientManager httpClientManager;

  private volatile CachedKeys cachedKeys;

  /**
   * A validated ID token: the token as issued, kept as the logout hint, and its claims.
   */
  public record IdToken(String raw, JWTClaimsSet claims)
  {
  }

  private record CachedKeys(String jwksUrl, String jwks, boolean useTrustStore, JWKSource<SecurityContext> source)
  {
  }

  @Autowired
  public OidcClient(final HttpClientManager httpClientManager) {
    this.httpClientManager = requireNonNull(httpClientManager);
  }

  /**
   * A random, URL safe value for state, nonce or a PKCE verifier.
   */
  public String randomValue() {
    byte[] bytes = new byte[32];
    random.nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  public URI authorizationUri(
      final OAuth2Settings settings,
      final String redirectUri,
      final String state,
      final String nonce,
      final String codeVerifier)
  {
    Map<String, String> params = new LinkedHashMap<>();
    params.put("scope", DEFAULT_SCOPE);
    customParams(settings.authorizationCustomParams).forEach(params::put);
    params.put("response_type", "code");
    params.put("client_id", settings.clientId);
    params.put("redirect_uri", redirectUri);
    params.put("state", state);
    params.put("nonce", nonce);
    params.put("code_challenge", codeChallenge(codeVerifier));
    params.put("code_challenge_method", "S256");
    String base = settings.idpAuthorizationUrl;
    return URI.create(base + (base.contains("?") ? "&" : "?") + form(params));
  }

  /**
   * Redeems the authorization code and returns the validated ID token.
   *
   * @throws OidcException when the provider refuses the code or the ID token is not valid
   */
  public IdToken redeem(
      final OAuth2Settings settings,
      final char[] clientSecret,
      final String code,
      final String redirectUri,
      final String codeVerifier,
      final String nonce)
  {
    Map<String, String> params = new LinkedHashMap<>();
    customParams(settings.tokenRequestCustomParams).forEach(params::put);
    params.put("grant_type", "authorization_code");
    params.put("code", code);
    params.put("redirect_uri", redirectUri);
    params.put("code_verifier", codeVerifier);
    params.put("client_id", settings.clientId);

    String basic = urlEncode(settings.clientId) + ":" + urlEncode(new String(clientSecret));
    HttpPost request = new HttpPost(settings.idpTokenUrl);
    request.setHeader("Accept", "application/json");
    request.setHeader("Authorization",
        "Basic " + Base64.getEncoder().encodeToString(basic.getBytes(StandardCharsets.UTF_8)));
    request.setEntity(new StringEntity(form(params), ContentType.APPLICATION_FORM_URLENCODED));

    Response response;
    try {
      response = execute(settings, request);
    }
    catch (IOException e) {
      throw new OidcException("The token endpoint could not be reached: " + e.getMessage(), e);
    }

    Map<String, Object> body;
    try {
      body = JSONObjectUtils.parse(response.body());
    }
    catch (ParseException e) {
      throw new OidcException("The token endpoint returned HTTP " + response.status() + " without JSON", e);
    }
    if (response.status() != 200) {
      throw new OidcException("The token endpoint refused the authorization code: HTTP " + response.status()
          + " " + Objects.toString(body.get("error"), "") + " " + Objects.toString(body.get("error_description"), ""));
    }
    Object idToken = body.get("id_token");
    if (!(idToken instanceof String token)) {
      throw new OidcException("The token endpoint returned no ID token; is the openid scope requested?");
    }
    return new IdToken(token, validate(settings, token, nonce));
  }

  /**
   * Validates an ID token issued to the configured client for the given nonce.
   */
  public JWTClaimsSet validate(final OAuth2Settings settings, final String idToken, final String nonce) {
    DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
    processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.parse(settings.idpJwsAlgorithm),
        keys(settings)));
    // Nimbus probes these sets with null, which immutable Set.of(...) sets reject
    DefaultJWTClaimsVerifier<SecurityContext> verifier = new DefaultJWTClaimsVerifier<>(
        new HashSet<>(List.of(settings.clientId)),
        new JWTClaimsSet.Builder().issuer(settings.issuer).claim("nonce", nonce).build(),
        new HashSet<>(List.of("iss", "sub", "iat", "exp")),
        new HashSet<>());
    verifier.setMaxClockSkew(MAX_CLOCK_SKEW_SECONDS);
    processor.setJWTClaimsSetVerifier(verifier);
    try {
      return processor.process(idToken, null);
    }
    catch (ParseException | BadJOSEException | JOSEException e) {
      throw new OidcException("The ID token is not valid: " + e.getMessage(), e);
    }
  }

  private JWKSource<SecurityContext> keys(final OAuth2Settings settings) {
    CachedKeys cached = cachedKeys;
    if (cached != null && cached.jwksUrl().equals(settings.idpJwksUrl) && cached.jwks().equals(settings.idpJwks)
        && cached.useTrustStore() == settings.useTrustStore) {
      return cached.source();
    }
    JWKSource<SecurityContext> source;
    if (!settings.idpJwks.isEmpty()) {
      try {
        source = new ImmutableJWKSet<>(JWKSet.parse(settings.idpJwks));
      }
      catch (ParseException e) {
        throw new OidcException("The configured JSON Web Keys are not valid", e);
      }
    }
    else {
      try {
        // caches the keys and refetches them when a token is signed with an unknown key id, so rotation just works
        source = JWKSourceBuilder.<SecurityContext>create(new URL(settings.idpJwksUrl), url -> {
          Response response = execute(settings, new HttpGet(url.toString()));
          if (response.status() != 200) {
            throw new IOException("HTTP " + response.status() + " from " + url);
          }
          return new Resource(response.body(), response.contentType());
        }).build();
      }
      catch (IOException e) {
        throw new OidcException("The JSON Web Key URL is not valid", e);
      }
    }
    cachedKeys = new CachedKeys(settings.idpJwksUrl, settings.idpJwks, settings.useTrustStore, source);
    return source;
  }

  private record Response(int status, String body, String contentType)
  {
  }

  private Response execute(final OAuth2Settings settings, final HttpUriRequest request) throws IOException {
    try (CloseableHttpClient client = httpClientManager.create(plan -> {
      // a redirect would carry the client credentials to wherever it points
      plan.getRequest().setRedirectsEnabled(false);
      if (settings.useTrustStore) {
        plan.getAttributes().put(SSLContextSelector.USE_TRUST_STORE, Boolean.TRUE);
      }
    }); CloseableHttpResponse response = client.execute(request)) {
      HttpEntity entity = response.getEntity();
      String body = "";
      String contentType = null;
      if (entity != null) {
        contentType = entity.getContentType() == null ? null : entity.getContentType().getValue();
        try (InputStream in = entity.getContent()) {
          byte[] bytes = in.readNBytes(MAX_RESPONSE_BYTES + 1);
          if (bytes.length > MAX_RESPONSE_BYTES) {
            throw new IOException("The response from " + request.getURI() + " is too large");
          }
          body = new String(bytes, StandardCharsets.UTF_8);
        }
      }
      return new Response(response.getStatusLine().getStatusCode(), body, contentType);
    }
  }

  private static Map<String, String> customParams(final Map<String, String> params) {
    if (params == null) {
      return Map.of();
    }
    return params.entrySet().stream()
        .filter(entry -> entry.getKey() != null && entry.getValue() != null)
        .filter(entry -> !RESERVED_PARAMS.contains(entry.getKey()))
        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> b, LinkedHashMap::new));
  }

  static String codeChallenge(final String codeVerifier) {
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256").digest(codeVerifier.getBytes(StandardCharsets.US_ASCII));
      return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
    }
    catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static String form(final Map<String, String> params) {
    return params.entrySet().stream()
        .map(entry -> urlEncode(entry.getKey()) + "=" + urlEncode(entry.getValue()))
        .collect(Collectors.joining("&"));
  }

  private static String urlEncode(final String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }

  /**
   * The sign-in through the identity provider failed; the message is safe to log but not to show to the user.
   */
  public static class OidcException
      extends RuntimeException
  {
    public OidcException(final String message) {
      super(message);
    }

    public OidcException(final String message, final Throwable cause) {
      super(message, cause);
    }
  }
}
