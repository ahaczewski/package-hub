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
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import javax.annotation.Nullable;

import org.sonatype.nexus.common.app.BaseUrlHolder;
import org.sonatype.nexus.common.event.EventManager;
import org.sonatype.nexus.oauth2.internal.OidcClient.IdToken;
import org.sonatype.nexus.oauth2.internal.OidcClient.OidcException;
import org.sonatype.nexus.oauth2.internal.persist.OAuth2UserData;
import org.sonatype.nexus.oauth2.internal.persist.OAuth2UserStore;
import org.sonatype.nexus.security.authc.LoginEvent;
import org.sonatype.nexus.security.realm.RealmManager;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.nimbusds.jwt.JWTClaimsSet;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.session.Session;
import org.apache.shiro.subject.Subject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Signs users in through the identity provider. {@code /oidc/login} starts the authorization code flow (the
 * {@code hash} parameter, base64 encoded, is the UI location to return to); the provider sends the browser back to
 * {@code /oidc/callback}, which redeems the code, validates the ID token and starts a session.
 * <p>
 * Each started sign-in is remembered for a few minutes under its {@code state} and can complete once, only in the
 * browser that started it (a cookie binds it), which stops replayed codes and forced sign-ins.
 */
@Component
@WebServlet({OidcLoginServlet.LOGIN_PATH, OidcLoginServlet.CALLBACK_PATH})
public class OidcLoginServlet
    extends HttpServlet
{
  static final String LOGIN_PATH = "/oidc/login";

  static final String CALLBACK_PATH = "/oidc/callback";

  static final String BINDING_COOKIE = "NXOIDC";

  static final String ID_TOKEN_ATTRIBUTE = OidcLoginServlet.class.getName() + ".idToken";

  private static final int MAX_USER_ID_LENGTH = 400;

  private static final Logger log = LoggerFactory.getLogger(OidcLoginServlet.class);

  private final OAuth2ConfigurationManager configuration;

  private final OidcClient client;

  private final OAuth2UserStore users;

  private final OAuth2Realm realm;

  private final RealmManager realmManager;

  private final EventManager eventManager;

  private final Cache<String, Pending> pending = CacheBuilder.newBuilder()
      .expireAfterWrite(10, TimeUnit.MINUTES)
      .maximumSize(10_000)
      .build();

  private record Pending(String nonce, String codeVerifier, byte[] bindingHash, String redirectUri,
                         @Nullable String returnTo)
  {
  }

  @Autowired
  public OidcLoginServlet(
      final OAuth2ConfigurationManager configuration,
      final OidcClient client,
      final OAuth2UserStore users,
      final OAuth2Realm realm,
      final RealmManager realmManager,
      final EventManager eventManager)
  {
    this.configuration = requireNonNull(configuration);
    this.client = requireNonNull(client);
    this.users = requireNonNull(users);
    this.realm = requireNonNull(realm);
    this.realmManager = requireNonNull(realmManager);
    this.eventManager = requireNonNull(eventManager);
  }

  @Override
  protected void doGet(final HttpServletRequest request, final HttpServletResponse response) throws IOException {
    response.setHeader("Cache-Control", "no-store");
    Optional<OAuth2Settings> settings = configuration.get();
    if (settings.isEmpty() || !realmManager.isRealmEnabled(OAuth2Realm.NAME)) {
      response.sendError(HttpServletResponse.SC_NOT_FOUND, "OAuth 2.0 sign-in is not enabled");
      return;
    }
    if (CALLBACK_PATH.equals(request.getServletPath())) {
      callback(settings.get(), request, response);
    }
    else {
      login(settings.get(), request, response);
    }
  }

  private void login(final OAuth2Settings settings, final HttpServletRequest request,
                     final HttpServletResponse response) throws IOException
  {
    String state = client.randomValue();
    String nonce = client.randomValue();
    String codeVerifier = client.randomValue();
    String binding = client.randomValue();
    String redirectUri = BaseUrlHolder.get() + CALLBACK_PATH;
    pending.put(state, new Pending(nonce, codeVerifier, sha256(binding), redirectUri,
        returnTo(request.getParameter("hash"))));
    setBindingCookie(request, response, binding, -1);
    response.sendRedirect(client.authorizationUri(settings, redirectUri, state, nonce, codeVerifier).toString());
  }

  private void callback(final OAuth2Settings settings, final HttpServletRequest request,
                        final HttpServletResponse response) throws IOException
  {
    String state = request.getParameter("state");
    Pending started = state == null ? null : pending.asMap().remove(state);
    setBindingCookie(request, response, "", 0);
    try {
      if (started == null) {
        throw new OidcException("Unknown, expired or already used sign-in state");
      }
      if (!MessageDigest.isEqual(started.bindingHash(), sha256(bindingCookie(request)))) {
        throw new OidcException("The sign-in was started in another browser");
      }
      if (request.getParameter("error") != null) {
        throw new OidcException("The identity provider refused the sign-in: " + request.getParameter("error"));
      }
      String code = request.getParameter("code");
      if (code == null || code.isEmpty()) {
        throw new OidcException("No authorization code");
      }
      IdToken idToken = client.redeem(settings, configuration.clientSecret(settings), code, started.redirectUri(),
          started.codeVerifier(), started.nonce());
      String userId = signIn(settings, idToken);
      log.info("User {} signed in through the identity provider", userId);
      String base = BaseUrlHolder.get();
      response.sendRedirect(base + "/" + (started.returnTo() != null ? "#" + started.returnTo() : ""));
    }
    catch (OidcException e) {
      log.warn("Sign-in through the identity provider failed: {}", e.getMessage(), log.isDebugEnabled() ? e : null);
      response.sendError(HttpServletResponse.SC_FORBIDDEN, "Sign-in through the identity provider failed");
    }
  }

  private String signIn(final OAuth2Settings settings, final IdToken idToken) {
    JWTClaimsSet claims = idToken.claims();
    String userId = stringClaim(claims, settings.usernameClaim);
    if (userId == null || userId.isBlank() || userId.length() > MAX_USER_ID_LENGTH) {
      throw new OidcException("The ID token has no usable username claim " + settings.usernameClaim);
    }
    for (Map.Entry<String, String> required : settings.exactMatchClaims.entrySet()) {
      if (!claimMatches(claims.getClaim(required.getKey()), required.getValue())) {
        throw new OidcException("User " + userId + " does not have " + required.getKey() + "=" + required.getValue());
      }
    }

    OAuth2UserData user = new OAuth2UserData();
    user.setUserId(userId);
    user.setFirstName(stringClaim(claims, settings.firstNameClaim));
    user.setLastName(stringClaim(claims, settings.lastNameClaim));
    user.setEmail(stringClaim(claims, settings.emailClaim));
    user.setGroupSet(listClaim(claims, settings.groupsClaim));
    user.setLastLogin(OffsetDateTime.now());
    users.save(user);
    realm.refresh(userId);

    Subject subject = SecurityUtils.getSubject();
    if (subject.isAuthenticated() || subject.isRemembered()) {
      subject.logout();
    }
    // a fresh session, so one fixed before sign-in is not carried into the signed-in session
    Session previous = subject.getSession(false);
    if (previous != null) {
      previous.stop();
    }
    subject.login(new OidcAuthenticationToken(userId));
    subject.getSession().setAttribute(ID_TOKEN_ATTRIBUTE, idToken.raw());
    eventManager.post(new LoginEvent(userId, OAuth2Realm.NAME));
    return userId;
  }

  @Nullable
  private static String stringClaim(final JWTClaimsSet claims, final String name) {
    if (name == null || name.isEmpty()) {
      return null;
    }
    Object value = claims.getClaim(name);
    return value instanceof String string ? string : value == null ? null : value.toString();
  }

  private static List<String> listClaim(final JWTClaimsSet claims, final String name) {
    List<String> values = new ArrayList<>();
    if (name == null || name.isEmpty()) {
      return values;
    }
    Object value = claims.getClaim(name);
    if (value instanceof Collection<?> collection) {
      collection.stream().filter(item -> item != null).map(Object::toString).forEach(values::add);
    }
    else if (value != null) {
      values.add(value.toString());
    }
    return values;
  }

  private static boolean claimMatches(@Nullable final Object value, final String expected) {
    if (value instanceof Collection<?> collection) {
      return collection.stream().anyMatch(item -> item != null && expected.equals(item.toString()));
    }
    return value != null && expected.equals(value.toString());
  }

  /**
   * The UI location to return to; it only ever becomes the fragment of the base URL, so it cannot redirect elsewhere.
   */
  @Nullable
  static String returnTo(@Nullable final String hash) {
    if (hash == null || hash.isEmpty()) {
      return null;
    }
    try {
      String decoded = new String(Base64.getDecoder().decode(hash), StandardCharsets.UTF_8);
      if (decoded.startsWith("#")) {
        decoded = decoded.substring(1);
      }
      return decoded.isEmpty() || decoded.chars().anyMatch(Character::isISOControl) ? null : decoded;
    }
    catch (IllegalArgumentException e) {
      return null;
    }
  }

  private static String bindingCookie(final HttpServletRequest request) {
    Cookie[] cookies = request.getCookies();
    if (cookies != null) {
      for (Cookie cookie : cookies) {
        if (BINDING_COOKIE.equals(cookie.getName())) {
          return cookie.getValue();
        }
      }
    }
    return "";
  }

  private static void setBindingCookie(
      final HttpServletRequest request,
      final HttpServletResponse response,
      final String value,
      final int maxAge)
  {
    String path = request.getContextPath() + "/oidc";
    boolean secure = request.isSecure() || BaseUrlHolder.get().startsWith("https:");
    // SameSite=Lax: the provider's redirect back is a top-level navigation, which still carries the cookie
    response.addHeader("Set-Cookie", BINDING_COOKIE + "=" + value + "; Path=" + path + "; HttpOnly; SameSite=Lax"
        + (maxAge >= 0 ? "; Max-Age=" + maxAge : "") + (secure ? "; Secure" : ""));
  }

  private static byte[] sha256(final String value) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
    }
    catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
