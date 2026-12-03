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
package org.sonatype.nexus.repository.docker.internal;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.sonatype.nexus.common.hash.HashAlgorithm;
import org.sonatype.nexus.repository.Facet;
import org.sonatype.nexus.repository.cache.CacheController;
import org.sonatype.nexus.repository.config.Configuration;
import org.sonatype.nexus.repository.content.facet.ContentProxyFacetSupport;
import org.sonatype.nexus.repository.content.fluent.FluentAsset;
import org.sonatype.nexus.repository.docker.internal.DockerManifests.InvalidManifestException;
import org.sonatype.nexus.repository.docker.internal.DockerManifests.Manifest;
import org.sonatype.nexus.repository.docker.internal.DockerPaths.DockerPath;
import org.sonatype.nexus.repository.httpclient.HttpClientFacet;
import org.sonatype.nexus.repository.httpclient.RemoteBlockedIOException;
import org.sonatype.nexus.repository.view.Content;
import org.sonatype.nexus.repository.view.Context;
import org.sonatype.nexus.repository.view.payloads.TempBlob;
import org.sonatype.nexus.validation.ssrf.AntiSsrfService;

import com.fasterxml.jackson.databind.JsonNode;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.net.InternetDomainName;
import jakarta.validation.ValidationException;
import org.apache.http.Header;
import org.apache.http.HttpHeaders;
import org.apache.http.HttpResponse;
import org.apache.http.auth.AuthScope;
import org.apache.http.auth.Credentials;
import org.apache.http.auth.UsernamePasswordCredentials;
import org.apache.http.client.CredentialsProvider;
import org.apache.http.client.HttpClient;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.Configurable;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.methods.HttpRequestBase;
import org.apache.http.client.protocol.HttpClientContext;
import org.apache.http.client.utils.HttpClientUtils;
import org.apache.http.client.utils.URIBuilder;
import org.apache.http.impl.client.BasicCredentialsProvider;
import org.apache.http.util.EntityUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.P_ARTIFACT_TYPE;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.P_MEDIA_TYPE;
import static org.sonatype.nexus.repository.docker.internal.DockerPaths.P_SUBJECT;

/**
 * Proxies a remote registry. Speaks the registry token protocol (an anonymous token, or one obtained with the
 * repository's remote credentials) and follows blob redirects to storage without forwarding the token, since
 * storage hosts reject requests carrying a second authorization scheme.
 */
@Facet.Exposed
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class DockerProxyFacet
    extends ContentProxyFacetSupport
{
  private static final Pattern CHALLENGE_PARAM = Pattern.compile("(\\w+)=\"([^\"]*)\"");

  private static final int MAX_REDIRECTS = 5;

  private static final long DEFAULT_TOKEN_SECONDS = 60;

  // tokens are per image name, which clients choose, so the cache must be bounded
  private final Cache<String, Token> tokens =
      CacheBuilder.newBuilder().maximumSize(1000).expireAfterWrite(Duration.ofHours(1)).build();

  private AntiSsrfService antiSsrfService;

  private record Token(String value, Instant expires)
  {
  }

  @Override
  protected void doConfigure(final Configuration configuration) throws Exception {
    super.doConfigure(configuration);
    // tokens obtained with the previous remote credentials must not outlive them
    tokens.invalidateAll();
  }

  @Autowired
  @Override
  protected void configureAntiSsrfService(final AntiSsrfService antiSsrfService) {
    super.configureAntiSsrfService(antiSsrfService);
    this.antiSsrfService = antiSsrfService;
  }

  @Nullable
  @Override
  protected Content getCachedContent(final Context context) {
    DockerPath path = path(context);
    return switch (path.kind()) {
      case MANIFEST -> content().manifest(path.name(), path.reference()).map(FluentAsset::download).orElse(null);
      case BLOB -> content().blob(path.reference()).map(FluentAsset::download).orElse(null);
      default -> null;
    };
  }

  @Override
  protected Content store(final Context context, final Content content) throws IOException {
    DockerPath path = path(context);
    if (path.kind() == DockerPaths.Kind.BLOB) {
      try (InputStream in = content.openInputStream(); TempBlob tempBlob = content().tempBlob(in, null)) {
        String actual = "sha256:" + tempBlob.getHashes().get(HashAlgorithm.SHA256);
        if (!actual.equals(path.reference())) {
          throw new IOException("Remote blob " + path.reference() + " has digest " + actual);
        }
        return content().putBlob(path.reference(), tempBlob).markAsCached(content).download();
      }
    }
    byte[] bytes;
    try (InputStream in = content.openInputStream()) {
      bytes = in.readNBytes(DockerManifests.MAX_SIZE + 1);
    }
    if (bytes.length > DockerManifests.MAX_SIZE) {
      throw new IOException("Remote manifest " + path.reference() + " is too large");
    }
    String digest = DockerHostedHandler.sha256(bytes);
    if (path.isDigest() && !path.reference().equals(digest)) {
      throw new IOException("Remote manifest " + path.reference() + " has digest " + digest);
    }
    Manifest manifest;
    try {
      manifest = DockerManifests.parse(bytes, content.getContentType());
    }
    catch (InvalidManifestException e) {
      throw new IOException("Remote manifest " + path.reference() + " is not supported: " + e.getMessage());
    }
    Map<String, Object> attributes = new LinkedHashMap<>();
    attributes.put(P_MEDIA_TYPE, manifest.mediaType());
    if (manifest.subject() != null) {
      attributes.put(P_SUBJECT, manifest.subject());
    }
    if (manifest.artifactType() != null) {
      attributes.put(P_ARTIFACT_TYPE, manifest.artifactType());
    }
    FluentAsset asset = content().putManifest(path.name(), path.isDigest() ? null : path.reference(), digest,
        manifest.mediaType(), bytes, attributes);
    if (!path.isDigest()) {
      content().manifest(path.name(), digest).ifPresent(byDigest -> byDigest.markAsCached(content));
    }
    return asset.markAsCached(content).download();
  }

  @Override
  protected String getUrl(@Nonnull final Context context) {
    DockerPath path = path(context);
    String kind = path.kind() == DockerPaths.Kind.BLOB ? "/blobs/" : "/manifests/";
    return remoteBase() + "/v2/" + remoteName(path.name()) + kind + path.reference();
  }

  @Nonnull
  @Override
  protected CacheController getCacheController(@Nonnull final Context context) {
    DockerPath path = path(context);
    return path.kind() == DockerPaths.Kind.MANIFEST && !path.isDigest()
        ? cacheControllerHolder.getMetadataCacheController()
        : cacheControllerHolder.getContentCacheController();
  }

  /**
   * A HEAD from a client still needs the whole manifest to answer with its digest and to cache it.
   */
  @Override
  protected HttpRequestBase buildFetchHttpRequest(final URI uri, final Context context) {
    HttpGet get = new HttpGet(uri);
    if (path(context).kind() == DockerPaths.Kind.MANIFEST) {
      get.setHeader(HttpHeaders.ACCEPT, DockerManifests.ACCEPT);
    }
    return get;
  }

  @Override
  protected boolean shouldSkipStoreForHead() {
    return false;
  }

  @Override
  protected HttpResponse execute(final Context context, final HttpClient client, final HttpRequestBase request)
      throws IOException
  {
    return send(client, request);
  }

  /**
   * Lists the tags of an image at the remote registry, or returns {@code null} when it does not answer.
   */
  @Nullable
  public List<String> remoteTags(final String name) {
    HttpClient client = facet(HttpClientFacet.class).getHttpClient();
    HttpGet get = new HttpGet(URI.create(remoteBase() + "/v2/" + remoteName(name) + "/tags/list"));
    HttpResponse response = null;
    try {
      response = send(client, get);
      if (response.getStatusLine().getStatusCode() != 200 || response.getEntity() == null) {
        return null;
      }
      JsonNode tags = DockerResponses.MAPPER.readTree(EntityUtils.toString(response.getEntity(), UTF_8)).path("tags");
      List<String> result = new ArrayList<>();
      tags.forEach(tag -> result.add(tag.asText()));
      return result;
    }
    catch (IOException e) {
      log.debug("Could not list tags of {} at {}", name, remoteBase(), e);
      return null;
    }
    finally {
      HttpClientUtils.closeQuietly(response);
    }
  }

  private HttpResponse send(final HttpClient client, final HttpRequestBase request) throws IOException {
    RequestConfig base = client instanceof Configurable configurable && configurable.getConfig() != null
        ? configurable.getConfig() : RequestConfig.DEFAULT;
    request.setConfig(RequestConfig.copy(base).setRedirectsEnabled(false).build());
    validateHost(request.getURI());
    String scopeKey = request.getURI().getHost() + request.getURI().getPath().replaceAll("/(manifests|blobs|tags)/.*$", "");
    Token token = tokens.getIfPresent(scopeKey);
    if (token != null && token.expires().isAfter(Instant.now())) {
      request.setHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token.value());
    }
    HttpClientContext httpContext = HttpClientContext.create();
    HttpResponse response = client.execute(request, httpContext);
    Header challenge = response.getFirstHeader(HttpHeaders.WWW_AUTHENTICATE);
    if (response.getStatusLine().getStatusCode() == 401 && challenge != null
        && challenge.getValue().regionMatches(true, 0, "Bearer ", 0, 7))
    {
      Token fresh;
      try {
        fresh = fetchToken(client, httpContext, request.getURI(), challenge.getValue());
      }
      catch (IOException | RuntimeException e) {
        HttpClientUtils.closeQuietly(response);
        throw e;
      }
      if (fresh != null) {
        HttpClientUtils.closeQuietly(response);
        tokens.put(scopeKey, fresh);
        request.setHeader(HttpHeaders.AUTHORIZATION, "Bearer " + fresh.value());
        response = client.execute(request, HttpClientContext.create());
      }
    }
    for (int i = 0; i < MAX_REDIRECTS && isRedirect(response); i++) {
      URI location = request.getURI().resolve(response.getFirstHeader(HttpHeaders.LOCATION).getValue());
      HttpClientUtils.closeQuietly(response);
      validateHost(location);
      HttpGet redirected = new HttpGet(location);
      redirected.setConfig(request.getConfig());
      // redirects lead to storage hosts, which must not see the remote credentials
      response = client.execute(redirected, withoutCredentials());
    }
    return response;
  }

  /**
   * Token realms and redirect targets come from the remote, so they get the same private network check as the
   * remote URL itself.
   */
  private void validateHost(final URI uri) throws RemoteBlockedIOException {
    if (antiSsrfService == null || uri.getHost() == null) {
      return;
    }
    try {
      antiSsrfService.validateHost(uri.getHost());
    }
    catch (ValidationException e) {
      throw new RemoteBlockedIOException("Access to remote " + uri + " blocked: " + e.getMessage());
    }
  }

  private static boolean isRedirect(final HttpResponse response) {
    int status = response.getStatusLine().getStatusCode();
    return (status == 301 || status == 302 || status == 303 || status == 307 || status == 308)
        && response.getFirstHeader(HttpHeaders.LOCATION) != null;
  }

  @Nullable
  private Token fetchToken(
      final HttpClient client,
      final HttpClientContext httpContext,
      final URI registry,
      final String challenge) throws IOException
  {
    Map<String, String> params = new LinkedHashMap<>();
    Matcher matcher = CHALLENGE_PARAM.matcher(challenge);
    while (matcher.find()) {
      params.put(matcher.group(1), matcher.group(2));
    }
    String realm = params.get("realm");
    if (realm == null) {
      return null;
    }
    HttpGet get;
    try {
      URIBuilder uri = new URIBuilder(realm);
      if (params.containsKey("service")) {
        uri.addParameter("service", params.get("service"));
      }
      if (params.containsKey("scope")) {
        uri.addParameter("scope", params.get("scope"));
      }
      get = new HttpGet(uri.build());
    }
    catch (URISyntaxException e) {
      log.warn("Remote registry {} sent an invalid token realm {}", registry.getHost(), realm);
      return null;
    }
    validateHost(get.getURI());
    Credentials credentials = credentials(httpContext, registry);
    if (credentials instanceof UsernamePasswordCredentials basic && trustedRealm(registry, get.getURI())) {
      String pair = basic.getUserName() + ":" + basic.getPassword();
      get.setHeader(HttpHeaders.AUTHORIZATION, "Basic " + Base64.getEncoder().encodeToString(pair.getBytes(UTF_8)));
    }
    HttpResponse response = client.execute(get, withoutCredentials());
    try {
      if (response.getStatusLine().getStatusCode() != 200 || response.getEntity() == null) {
        log.warn("Remote registry token service {} answered {}", get.getURI().getHost(), response.getStatusLine());
        return null;
      }
      JsonNode body = DockerResponses.MAPPER.readTree(EntityUtils.toString(response.getEntity(), UTF_8));
      String value = body.path("token").asText(body.path("access_token").asText(""));
      if (value.isEmpty()) {
        return null;
      }
      long seconds = Math.max(DEFAULT_TOKEN_SECONDS, body.path("expires_in").asLong(DEFAULT_TOKEN_SECONDS));
      // renew ahead of expiry so a token never runs out mid-transfer
      return new Token(value, Instant.now().plusSeconds(seconds - 30));
    }
    finally {
      HttpClientUtils.closeQuietly(response);
    }
  }

  /**
   * Whether the remote credentials may go to the token service a remote names: only over https (unless the
   * registry itself is plain http) and only to the registry host or a host under its parent domain, like
   * {@code auth.docker.io} for {@code registry-1.docker.io}. Other realms get an anonymous token request.
   */
  static boolean trustedRealm(final URI registry, final URI realm) {
    String host = registry.getHost();
    String realmHost = realm.getHost();
    if (host == null || realmHost == null
        || (!"https".equalsIgnoreCase(realm.getScheme()) && "https".equalsIgnoreCase(registry.getScheme())))
    {
      return false;
    }
    host = host.toLowerCase(Locale.ROOT);
    realmHost = realmHost.toLowerCase(Locale.ROOT);
    if (realmHost.equals(host)) {
      return true;
    }
    int dot = host.indexOf('.');
    String parent = dot < 0 ? "" : host.substring(dot + 1);
    // siblings under a shared suffix such as co.uk belong to somebody else
    return parent.contains(".") && InternetDomainName.isValid(parent)
        && !InternetDomainName.from(parent).isPublicSuffix() && (realmHost.equals(parent) || realmHost.endsWith("." + parent));
  }

  private static HttpClientContext withoutCredentials() {
    HttpClientContext context = HttpClientContext.create();
    context.setCredentialsProvider(new BasicCredentialsProvider());
    return context;
  }

  @Nullable
  private static Credentials credentials(final HttpClientContext httpContext, final URI registry) {
    CredentialsProvider provider = httpContext.getCredentialsProvider();
    return provider == null ? null : provider.getCredentials(new AuthScope(registry.getHost(), registry.getPort()));
  }

  private String remoteBase() {
    String url = getRemoteUrl().toString();
    return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
  }

  /**
   * Docker Hub keeps official images under {@code library/}, which clients add implicitly.
   */
  private String remoteName(final String name) {
    String host = getRemoteUrl().getHost();
    boolean hub = host != null && (host.equals("docker.io") || host.endsWith(".docker.io"));
    return hub && !name.contains("/") ? "library/" + name : name;
  }

  private static DockerPath path(final Context context) {
    DockerPath path = DockerPaths.parse(context.getRequest().getPath());
    if (path == null || (path.kind() != DockerPaths.Kind.MANIFEST && path.kind() != DockerPaths.Kind.BLOB)) {
      throw new IllegalStateException("Not a manifest or blob path: " + context.getRequest().getPath());
    }
    return path;
  }

  private DockerContentFacet content() {
    return getRepository().facet(DockerContentFacet.class);
  }
}
