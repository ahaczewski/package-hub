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

import javax.annotation.Nullable;

import org.sonatype.nexus.repository.http.HttpMethods;
import org.sonatype.nexus.repository.security.ContentPermissionChecker;
import org.sonatype.nexus.repository.security.SecurityFacet;
import org.sonatype.nexus.repository.security.SecurityFacetSupport;
import org.sonatype.nexus.repository.security.SelectorEvaluationCache;
import org.sonatype.nexus.repository.security.VariableResolverAdapter;
import org.sonatype.nexus.repository.view.Request;
import org.sonatype.nexus.security.BreadActions;
import org.sonatype.nexus.security.anonymous.AnonymousHelper;
import org.sonatype.nexus.security.anonymous.AnonymousManager;

import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authz.AuthorizationException;
import org.apache.shiro.subject.Subject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Docker security facet. A push uploads with POST, PATCH and PUT and a client cannot tell a first push from an
 * update, so every write except DELETE needs the {@code add} privilege; replacing a tag with another image also
 * needs {@code edit}. A repository that forces basic authentication refuses anonymous requests.
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class DockerSecurityFacet
    extends SecurityFacetSupport
{
  private static final String OVERWRITE = DockerSecurityFacet.class.getName() + ".overwrite";

  private final AnonymousManager anonymousManager;

  @Autowired
  public DockerSecurityFacet(
      final DockerFormatSecurityContributor securityContributor,
      @Qualifier("simple") final VariableResolverAdapter variableResolverAdapter,
      final ContentPermissionChecker contentPermissionChecker,
      @Lazy final AnonymousManager anonymousManager)
  {
    super(securityContributor, variableResolverAdapter, contentPermissionChecker);
    this.anonymousManager = requireNonNull(anonymousManager);
  }

  /**
   * Checks the {@code edit} privilege a request needs to point an existing tag at another image.
   */
  static void ensureOverwritePermitted(final SecurityFacet securityFacet, final Request request) {
    request.getAttributes().set(OVERWRITE, true);
    try {
      securityFacet.ensurePermitted(request);
    }
    finally {
      request.getAttributes().remove(OVERWRITE);
    }
  }

  @Override
  public void ensurePermitted(final Request request, @Nullable final SelectorEvaluationCache selectorCache) {
    if (getRepository().optionalFacet(DockerConnectorFacet.class).map(DockerConnectorFacet::isForceBasicAuth)
        .orElse(false) && isAnonymous(SecurityUtils.getSubject(), anonymousManager))
    {
      throw new AuthorizationException();
    }
    super.ensurePermitted(request, selectorCache);
  }

  @Override
  protected String action(final Request request) {
    if (HttpMethods.PUT.equals(request.getAction())) {
      return request.getAttributes().contains(OVERWRITE) ? BreadActions.EDIT : BreadActions.ADD;
    }
    return super.action(request);
  }

  /**
   * Whether the subject is not a real user: unauthenticated, anonymous, or holding a token issued to anonymous.
   */
  static boolean isAnonymous(@Nullable final Subject subject, final AnonymousManager anonymousManager) {
    return subject == null || subject.getPrincipal() == null || !subject.isAuthenticated()
        || AnonymousHelper.isAnonymous(subject) || isAnonymousUser(subject.getPrincipal(), anonymousManager);
  }

  static boolean isAnonymousUser(final Object principal, final AnonymousManager anonymousManager) {
    return principal.equals(anonymousManager.getConfiguration().getUserId());
  }
}
