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
package org.sonatype.nexus.repository.pypi.datastore.internal;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

import org.sonatype.nexus.repository.Repository;
import org.sonatype.nexus.repository.http.HttpResponses;
import org.sonatype.nexus.repository.pypi.datastore.PypiContentFacet;
import org.sonatype.nexus.repository.pypi.internal.SignablePyPiPackage;
import org.sonatype.nexus.repository.view.Content;
import org.sonatype.nexus.repository.view.Context;
import org.sonatype.nexus.repository.view.Handler;
import org.sonatype.nexus.repository.view.PartPayload;
import org.sonatype.nexus.repository.view.Request;
import org.sonatype.nexus.repository.view.matchers.token.TokenMatcher;
import org.sonatype.nexus.repository.view.matchers.token.TokenMatcher.State;
import org.sonatype.nexus.repository.view.payloads.TempBlobPartPayload;

import org.springframework.stereotype.Component;

import static com.google.common.base.Preconditions.checkNotNull;
import static com.google.common.base.Preconditions.checkState;
import static org.sonatype.nexus.repository.pypi.PyPiPathUtils.name;
import static org.sonatype.nexus.repository.pypi.PyPiPathUtils.path;
import static org.sonatype.nexus.repository.pypi.internal.PyPiConstants.ACTION_FILE_UPLOAD;
import static org.sonatype.nexus.repository.pypi.internal.PyPiConstants.FIELD_ACTION;
import static org.sonatype.nexus.repository.pypi.internal.PyPiConstants.FIELD_CONTENT;
import static org.sonatype.nexus.repository.pypi.internal.PyPiConstants.GPG_SIGNATURE;
import static org.sonatype.nexus.repository.pypi.internal.PyPiStorageUtils.addAttribute;

/**
 * Request handlers of PyPI hosted repositories.
 *
 * @since 3.29
 */
@Component
public class PyPiHostedHandlers
{
  /**
   * Handle request for package.
   */
  final Handler getPackage = context -> {
    State state = context.getAttributes().require(TokenMatcher.State.class);
    Content content = context.getRepository().facet(PyPiHostedFacet.class).getPackage(path(state));
    if (content != null) {
      return HttpResponses.ok(content);
    }
    return HttpResponses.notFound();
  };

  /**
   * Handle request for root index.
   */
  final Handler getRootIndex = context -> {
    Content content = context.getRepository().facet(PyPiHostedFacet.class).getRootIndex();
    if (content != null) {
      return HttpResponses.ok(content);
    }
    return HttpResponses.notFound();
  };

  /**
   * Handle request for index.
   */
  final Handler getIndex = context -> {
    State state = context.getAttributes().require(TokenMatcher.State.class);
    Content content = context.getRepository().facet(PyPiHostedFacet.class).getIndex(name(state));
    if (content != null) {
      return HttpResponses.ok(content);
    }
    return HttpResponses.notFound();
  };

  /**
   * Handle an upload through the legacy upload API.
   */
  final Handler postContent = context -> {
    try (SignablePyPiPackage pyPiPackage = extractPayloads(context)) {
      String action = pyPiPackage.attributes().get(FIELD_ACTION);
      if (!ACTION_FILE_UPLOAD.equals(action)) {
        return HttpResponses.badRequest("Unsupported :action, found: " + action);
      }
      context.getRepository().facet(PyPiHostedFacet.class).upload(pyPiPackage);
      return HttpResponses.ok();
    }
  };

  /**
   * Extracts the uploaded content and populates the attributes with the other form fields. Exactly one file upload
   * with a field name of "content" must be present, or {@link IllegalStateException} is thrown.
   */
  private SignablePyPiPackage extractPayloads(final Context context) throws IOException {
    checkNotNull(context);
    Map<String, String> attributes = new LinkedHashMap<>();
    Request request = context.getRequest();
    TempBlobPartPayload contentBlob = null;
    TempBlobPartPayload signatureBlob = null;

    try {
      for (PartPayload payload : checkNotNull(request.getMultiparts())) {
        if (payload.isFormField()) {
          addAttribute(attributes, payload);
        }
        else if (FIELD_CONTENT.equals(payload.getFieldName())) {
          checkState(contentBlob == null);
          contentBlob = createBlobFromPayload(payload, context.getRepository());
        }
        else if (GPG_SIGNATURE.equals(payload.getFieldName())) {
          checkState(signatureBlob == null);
          signatureBlob = createBlobFromPayload(payload, context.getRepository());
        }
      }
      checkState(contentBlob != null);
      return new SignablePyPiPackage(contentBlob, attributes, signatureBlob);
    }
    catch (IOException | RuntimeException e) {
      for (TempBlobPartPayload created : new TempBlobPartPayload[]{contentBlob, signatureBlob}) {
        if (created != null) {
          created.getTempBlob().close();
        }
      }
      throw e;
    }
  }

  private TempBlobPartPayload createBlobFromPayload(
      final PartPayload payload,
      final Repository repository) throws IOException
  {
    PypiContentFacet contentFacet = repository.facet(PypiContentFacet.class);
    return new TempBlobPartPayload(payload, contentFacet.getTempBlob(payload));
  }
}
