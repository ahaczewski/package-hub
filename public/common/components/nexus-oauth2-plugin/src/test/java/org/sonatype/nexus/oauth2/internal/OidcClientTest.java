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
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.sonatype.nexus.oauth2.internal.OidcClient.IdToken;
import org.sonatype.nexus.oauth2.internal.OidcClient.OidcException;
import org.sonatype.nexus.httpclient.HttpClientManager;
import org.sonatype.nexus.httpclient.HttpClientPlan;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Runs the code flow against a minimal identity provider (token and JWKS endpoints) on a local HTTP server.
 */
public class OidcClientTest
{
  private static final String CLIENT_ID = "package-hub";

  private static final String ISSUER = "https://idp.example.org";

  private static final String SECRET = "s3cret:with/odd chars";

  private static final String REDIRECT = "https://hub.example.org/oidc/callback";

  private HttpServer server;

  private RSAKey key;

  private final AtomicReference<JWKSet> publishedKeys = new AtomicReference<>();

  private final AtomicReference<String> issuedToken = new AtomicReference<>();

  private final AtomicReference<Map<String, String>> tokenRequest = new AtomicReference<>();

  private final AtomicReference<String> tokenAuthorization = new AtomicReference<>();

  private final AtomicInteger jwksFetches = new AtomicInteger();

  private OidcClient underTest;

  private OAuth2Settings settings;

  @Before
  public void setUp() throws Exception {
    key = newKey("key-1");
    publishedKeys.set(new JWKSet(key.toPublicJWK()));

    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/token", exchange -> {
      tokenAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
      tokenRequest.set(form(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
      if ("bad-code".equals(tokenRequest.get().get("code"))) {
        respond(exchange, 400, "{\"error\":\"invalid_grant\"}");
      }
      else {
        respond(exchange, 200, "{\"access_token\":\"at\",\"token_type\":\"Bearer\",\"id_token\":\"" + issuedToken.get()
            + "\"}");
      }
    });
    server.createContext("/jwks", exchange -> {
      jwksFetches.incrementAndGet();
      respond(exchange, 200, publishedKeys.get().toString());
    });
    server.start();

    String base = "http://127.0.0.1:" + server.getAddress().getPort();
    settings = new OAuth2Settings();
    settings.clientId = CLIENT_ID;
    settings.idpAuthorizationUrl = base + "/authorize?tenant=1";
    settings.idpTokenUrl = base + "/token";
    settings.idpJwksUrl = base + "/jwks";
    settings.idpJwsAlgorithm = "RS256";
    settings.issuer = ISSUER;
    HttpClientManager httpClientManager = mock(HttpClientManager.class);
    when(httpClientManager.create(any())).thenAnswer(invocation -> {
      HttpClientPlan plan = new HttpClientPlan();
      invocation.<HttpClientPlan.Customizer>getArgument(0).customize(plan);
      return plan.getClient().setDefaultRequestConfig(plan.getRequest().build()).build();
    });
    underTest = new OidcClient(httpClientManager);
  }

  @After
  public void tearDown() {
    server.stop(0);
  }

  @Test
  public void authorizationRequestCarriesPkceStateAndNonceThatCustomParametersCannotOverride() {
    settings.authorizationCustomParams = new LinkedHashMap<>(Map.of("scope", "openid groups", "state", "evil",
        "prompt", "login"));

    URI uri = underTest.authorizationUri(settings, REDIRECT, "the-state", "the-nonce", "verifier");

    assertThat(uri.toString(), containsString("/authorize?tenant=1&"));
    Map<String, String> query = form(uri.getRawQuery());
    assertThat(query.get("state"), is("the-state"));
    assertThat(query.get("nonce"), is("the-nonce"));
    assertThat(query.get("scope"), is("openid groups"));
    assertThat(query.get("prompt"), is("login"));
    assertThat(query.get("response_type"), is("code"));
    assertThat(query.get("redirect_uri"), is(REDIRECT));
    assertThat(query.get("code_challenge_method"), is("S256"));
    assertThat(query.get("code_challenge"), is(OidcClient.codeChallenge("verifier")));
    assertThat(query.get("code_challenge"), not("verifier"));
  }

  @Test
  public void redeemsTheCodeAndValidatesTheIdToken() throws Exception {
    issuedToken.set(sign(key, claims("nonce-1").build()));

    IdToken idToken = underTest.redeem(settings, SECRET.toCharArray(), "code-1", REDIRECT, "verifier-1", "nonce-1");

    assertThat(idToken.claims().getSubject(), is("alice"));
    assertThat(idToken.claims().getStringListClaim("groups"), is(List.of("devs")));
    assertThat(idToken.raw(), is(issuedToken.get()));
    assertThat(tokenRequest.get().get("grant_type"), is("authorization_code"));
    assertThat(tokenRequest.get().get("code"), is("code-1"));
    assertThat(tokenRequest.get().get("code_verifier"), is("verifier-1"));
    assertThat(tokenRequest.get().get("redirect_uri"), is(REDIRECT));
    String basic = new String(Base64.getDecoder().decode(tokenAuthorization.get().substring("Basic ".length())),
        StandardCharsets.UTF_8);
    assertThat(basic, is("package-hub:s3cret%3Awith%2Fodd+chars"));
  }

  @Test
  public void refusedCodeFails() {
    OidcException e = assertThrows(OidcException.class,
        () -> underTest.redeem(settings, SECRET.toCharArray(), "bad-code", REDIRECT, "v", "n"));
    assertThat(e.getMessage(), containsString("invalid_grant"));
  }

  @Test
  public void rejectsAnotherNonce() throws Exception {
    assertInvalid(sign(key, claims("nonce-1").build()), "nonce-2");
  }

  @Test
  public void rejectsAnotherAudience() throws Exception {
    assertInvalid(sign(key, claims("n").audience("someone-else").build()), "n");
  }

  @Test
  public void rejectsAnotherIssuer() throws Exception {
    assertInvalid(sign(key, claims("n").issuer("https://evil.example.org").build()), "n");
  }

  @Test
  public void rejectsATokenWithoutIssuer() throws Exception {
    assertInvalid(sign(key, claims("n").issuer(null).build()), "n");
  }

  @Test
  public void rejectsAnExpiredToken() throws Exception {
    long now = System.currentTimeMillis();
    assertInvalid(sign(key, claims("n").issueTime(new Date(now - 3_600_000))
        .expirationTime(new Date(now - 600_000)).build()), "n");
  }

  @Test
  public void rejectsAForgedSignature() throws Exception {
    // same key id as the published key, different key material
    assertInvalid(sign(newKey("key-1"), claims("n").build()), "n");
  }

  @Test
  public void rejectsAnUnexpectedAlgorithm() throws Exception {
    settings.idpJwsAlgorithm = "ES256";
    assertInvalid(sign(key, claims("n").build()), "n");
  }

  @Test
  public void rejectsAnUnsignedToken() throws Exception {
    String unsigned = new com.nimbusds.jwt.PlainJWT(claims("n").build()).serialize();
    assertInvalid(unsigned, "n");
  }

  @Test
  public void picksUpRotatedKeys() throws Exception {
    assertThat(underTest.validate(settings, sign(key, claims("n").build()), "n").getSubject(), is("alice"));

    RSAKey rotated = newKey("key-2");
    publishedKeys.set(new JWKSet(rotated.toPublicJWK()));

    assertThat(underTest.validate(settings, sign(rotated, claims("n").build()), "n").getSubject(), is("alice"));
    assertThat(jwksFetches.get(), is(2));
  }

  @Test
  public void inlineKeysNeedNoFetch() throws Exception {
    settings.idpJwksUrl = "";
    settings.idpJwks = new JWKSet(key.toPublicJWK()).toString();

    assertThat(underTest.validate(settings, sign(key, claims("n").build()), "n").getSubject(), is("alice"));
    assertThat(jwksFetches.get(), is(0));
  }

  private void assertInvalid(final String token, final String nonce) {
    assertThrows(OidcException.class, () -> underTest.validate(settings, token, nonce));
  }

  private static JWTClaimsSet.Builder claims(final String nonce) {
    long now = System.currentTimeMillis();
    return new JWTClaimsSet.Builder()
        .issuer(ISSUER)
        .subject("alice")
        .audience(CLIENT_ID)
        .issueTime(new Date(now))
        .expirationTime(new Date(now + 300_000))
        .claim("nonce", nonce)
        .claim("groups", List.of("devs"));
  }

  private static RSAKey newKey(final String keyId) throws Exception {
    return new RSAKeyGenerator(2048).keyID(keyId).generate();
  }

  private static String sign(final RSAKey signingKey, final JWTClaimsSet claims) throws Exception {
    SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signingKey.getKeyID()).build(),
        claims);
    jwt.sign(new RSASSASigner(signingKey));
    return jwt.serialize();
  }

  private static Map<String, String> form(final String body) {
    Map<String, String> values = new LinkedHashMap<>();
    for (String pair : body.split("&")) {
      String[] parts = pair.split("=", 2);
      values.put(URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
          parts.length > 1 ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8) : "");
    }
    return values;
  }

  private static void respond(final HttpExchange exchange, final int status, final String body) throws IOException {
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length);
    exchange.getResponseBody().write(bytes);
    exchange.close();
  }
}
