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
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.sonatype.nexus.common.app.BaseUrlHolder;
import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.docker.DockerFormat;
import org.sonatype.nexus.repository.manager.RepositoryManager;
import org.sonatype.nexus.repository.view.Request;
import org.sonatype.nexus.repository.view.Response;
import org.sonatype.nexus.repository.view.ViewFacet;
import org.sonatype.nexus.security.anonymous.AnonymousManager;
import org.sonatype.nexus.security.realm.RealmManager;

import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authz.AuthorizationException;
import org.apache.shiro.subject.Subject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;
import static org.sonatype.nexus.repository.docker.internal.DockerResponses.API_VERSION;
import static org.sonatype.nexus.repository.docker.internal.DockerResponses.API_VERSION_HEADER;
import static org.sonatype.nexus.repository.http.HttpMethods.GET;
import static org.sonatype.nexus.repository.http.HttpMethods.HEAD;

/**
 * The registry endpoint clients talk to. On a repository's own port every {@code /v2} request belongs to that
 * repository; on the main port the first path segment names the repository ({@code host/<repository>/<image>}).
 * Answers the version check and token requests itself, forwards everything else to the repository and turns denied
 * access into the challenge that makes clients log in.
 */
@WebServlet(urlPatterns = "/v2/*")
@Component
public class DockerV2Servlet
    extends HttpServlet
{
  private static final Logger log = LoggerFactory.getLogger(DockerV2Servlet.class);

  private static final Pattern SAFE_PATH = Pattern.compile("(/[A-Za-z0-9_.:+-]+)*/?");

  private static final String BASIC_CHALLENGE = "Basic realm=\"Package Hub\"";

  private final RepositoryManager repositoryManager;

  private final DockerConnectors connectors;

  private final DockerTokenManager tokenManager;

  private final RealmManager realmManager;

  private final AnonymousManager anonymousManager;

  @Autowired
  public DockerV2Servlet(
      @Lazy final RepositoryManager repositoryManager,
      final DockerConnectors connectors,
      @Lazy final DockerTokenManager tokenManager,
      @Lazy final RealmManager realmManager,
      @Lazy final AnonymousManager anonymousManager)
  {
    this.repositoryManager = requireNonNull(repositoryManager);
    this.connectors = requireNonNull(connectors);
    this.tokenManager = requireNonNull(tokenManager);
    this.realmManager = requireNonNull(realmManager);
    this.anonymousManager = requireNonNull(anonymousManager);
  }

  @Override
  protected void service(final HttpServletRequest request, final HttpServletResponse response)
      throws ServletException, IOException
  {
    response.setHeader(API_VERSION_HEADER, API_VERSION);
    String path = request.getPathInfo() == null ? "/" : request.getPathInfo();
    Repository byPort = connectors.repository(request.getLocalPort()).map(repositoryManager::get).orElse(null);
    if (byPort != null) {
      handle(request, response, byPort, path, "/v2");
      return;
    }
    switch (path) {
      case "/" -> ping(request, response, false);
      case "/token" -> token(request, response);
      case "/_catalog" -> catalog(request, response);
      default -> {
        int slash = path.indexOf('/', 1);
        Repository repository = slash < 0 ? null : repositoryManager.get(path.substring(1, slash));
        if (repository == null || !DockerFormat.NAME.equals(repository.getFormat().getValue())
            || !repository.optionalFacet(DockerConnectorFacet.class).map(DockerConnectorFacet::isPathEnabled)
            .orElse(false))
        {
          error(response, 404, "NAME_UNKNOWN", "repository name not known to registry");
          return;
        }
        handle(request, response, repository, path.substring(slash), "/v2/" + repository.getName());
      }
    }
  }

  private void handle(
      final HttpServletRequest request,
      final HttpServletResponse response,
      final Repository repository,
      final String path,
      final String prefix) throws ServletException, IOException
  {
    boolean forceBasicAuth =
        repository.optionalFacet(DockerConnectorFacet.class).map(DockerConnectorFacet::isForceBasicAuth).orElse(false);
    if (path.equals("/") || path.isEmpty()) {
      ping(request, response, forceBasicAuth);
      return;
    }
    if (path.equals("/token") && prefix.equals("/v2")) {
      token(request, response);
      return;
    }
    if (!SAFE_PATH.matcher(path).matches() || path.contains("/./") || path.contains("/../") || path.endsWith("/.")
        || path.endsWith("/.."))
    {
      error(response, 404, "NAME_UNKNOWN", "repository name not known to registry");
      return;
    }
    if (forceBasicAuth && !isUser(SecurityUtils.getSubject())) {
      challenge(request, response, true, null);
      return;
    }
    request.setAttribute(DockerPaths.PREFIX_ATTR, prefix);
    try {
      request.getRequestDispatcher("/repository/" + repository.getName() + "/v2" + path).forward(request, response);
    }
    catch (AuthorizationException e) {
      challenge(request, response, forceBasicAuth, scope(prefix, path, request.getMethod()));
    }
    catch (ServletException e) {
      if (!(e.getCause() instanceof AuthorizationException)) {
        throw e;
      }
      challenge(request, response, forceBasicAuth, scope(prefix, path, request.getMethod()));
    }
  }

  private void ping(final HttpServletRequest request, final HttpServletResponse response, final boolean forceBasic)
      throws IOException
  {
    if (isUser(SecurityUtils.getSubject())) {
      response.setStatus(200);
      response.setContentType("application/json");
      response.getOutputStream().write("{}".getBytes());
      return;
    }
    challenge(request, response, forceBasic, null);
  }

  private void token(final HttpServletRequest request, final HttpServletResponse response) throws IOException {
    if (!GET.equals(request.getMethod()) && !HEAD.equals(request.getMethod())) {
      // containerd tries an OAuth2 POST first and falls back to GET with basic credentials on 404
      error(response, 404, "UNSUPPORTED", "use GET with basic authentication");
      return;
    }
    Subject subject = SecurityUtils.getSubject();
    boolean anonymous = !isUser(subject);
    if (subject.getPrincipals() == null || (anonymous && !anonymousManager.isEnabled())
        || !realmManager.isRealmEnabled(DockerToken.NAME))
    {
      response.setHeader("WWW-Authenticate", BASIC_CHALLENGE);
      error(response, 401, "UNAUTHORIZED", "authentication required");
      return;
    }
    String token = tokenManager.token(subject.getPrincipals());
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("token", token);
    body.put("access_token", token);
    body.put("issued_at", Instant.now().toString());
    response.setStatus(200);
    response.setContentType("application/json");
    response.getOutputStream().write(DockerResponses.json(body));
  }

  /**
   * Lists the images of every repository reachable by path based routing that the user may read, named the way
   * clients pull them.
   */
  private void catalog(final HttpServletRequest request, final HttpServletResponse response) throws IOException {
    List<String> names = new ArrayList<>();
    for (Repository repository : repositoryManager.browse()) {
      if (!DockerFormat.NAME.equals(repository.getFormat().getValue()) || !repository.getConfiguration().isOnline()
          || !repository.optionalFacet(DockerConnectorFacet.class).map(DockerConnectorFacet::isPathEnabled)
          .orElse(false))
      {
        continue;
      }
      try {
        Response listed = repository.facet(ViewFacet.class)
            .dispatch(new Request.Builder().action(GET).path("/v2/_catalog").build());
        if (listed.getStatus().isSuccessful() && listed.getPayload() != null) {
          try (InputStream in = listed.getPayload().openInputStream()) {
            DockerResponses.MAPPER.readTree(in).path("repositories")
                .forEach(name -> names.add(repository.getName() + "/" + name.asText()));
          }
        }
      }
      catch (AuthorizationException e) {
        log.trace("Not listing {} in the catalog", repository.getName());
      }
      catch (Exception e) {
        log.warn("Could not list the images of {}", repository.getName(), e);
      }
    }
    names.sort(null);
    Request.Builder paging = new Request.Builder().action(GET).path("/v2/_catalog");
    for (String parameter : List.of("n", "last")) {
      if (request.getParameter(parameter) != null) {
        paging.parameter(parameter, request.getParameter(parameter));
      }
    }
    Response page = DockerResponses.page(paging.build(), "/v2/_catalog", "repositories", names, Map.of());
    response.setStatus(page.getStatus().getCode());
    page.getHeaders().entries().forEach(header -> response.setHeader(header.getKey(), header.getValue()));
    response.setContentType("application/json");
    try (InputStream in = page.getPayload().openInputStream()) {
      in.transferTo(response.getOutputStream());
    }
  }

  private void challenge(
      final HttpServletRequest request,
      final HttpServletResponse response,
      final boolean forceBasic,
      final String scope) throws IOException
  {
    if (response.isCommitted()) {
      return;
    }
    response.reset();
    response.setHeader(API_VERSION_HEADER, API_VERSION);
    if (isUser(SecurityUtils.getSubject())) {
      error(response, 403, "DENIED", "requested access to the resource is denied");
      return;
    }
    if (forceBasic || !realmManager.isRealmEnabled(DockerToken.NAME)) {
      response.setHeader("WWW-Authenticate", BASIC_CHALLENGE);
    }
    else {
      String realm = baseUrl(request) + "/v2/token";
      StringBuilder value = new StringBuilder("Bearer realm=\"").append(realm).append("\",service=\"")
          .append(request.getServerName()).append('"');
      if (scope != null) {
        value.append(",scope=\"").append(scope).append('"');
      }
      response.setHeader("WWW-Authenticate", value.toString());
    }
    error(response, 401, "UNAUTHORIZED", "authentication required");
  }

  /**
   * The resource scope of a denied request, e.g. {@code repository:my-repo/alpine:pull,push}.
   */
  private static String scope(final String prefix, final String path, final String method) {
    DockerPaths.DockerPath parsed = DockerPaths.parse("/v2" + path);
    if (parsed == null || parsed.name() == null) {
      return null;
    }
    String name = DockerResponses.clientName(prefix, parsed.name());
    boolean read = GET.equals(method) || HEAD.equals(method);
    return "repository:" + name + (read ? ":pull" : ":pull,push");
  }

  private static String baseUrl(final HttpServletRequest request) {
    if (BaseUrlHolder.isSet()) {
      return BaseUrlHolder.get();
    }
    return request.getScheme() + "://" + request.getServerName() + ":" + request.getServerPort()
        + request.getContextPath();
  }

  private boolean isUser(final Subject subject) {
    return !DockerSecurityFacet.isAnonymous(subject, anonymousManager);
  }

  private static void error(final HttpServletResponse response, final int status, final String code,
      final String message) throws IOException
  {
    response.setStatus(status);
    response.setContentType("application/json");
    response.getOutputStream().write(DockerResponses.errorJson(code, message));
  }
}
