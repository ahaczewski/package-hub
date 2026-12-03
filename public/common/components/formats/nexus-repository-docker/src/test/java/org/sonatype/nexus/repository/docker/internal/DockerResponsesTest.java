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

import java.io.InputStream;
import java.util.List;
import java.util.Map;

import org.sonatype.nexus.repository.view.Request;
import org.sonatype.nexus.repository.view.Response;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;

public class DockerResponsesTest
{
  private static final List<String> TAGS = List.of("1.0", "1.1", "2.0", "latest");

  @Test
  public void pagesFollowTheLastAndNParameters() throws Exception {
    Response first = page(Map.of("n", "2"));
    assertThat(items(first), is(List.of("1.0", "1.1")));
    assertThat(first.getHeaders().get("Link"), is("</v2/app/tags/list?n=2&last=1.1>; rel=\"next\""));

    Response last = page(Map.of("n", "2", "last", "1.1"));
    assertThat(items(last), is(List.of("2.0", "latest")));
    assertThat(last.getHeaders().get("Link"), nullValue());
  }

  @Test
  public void withoutParametersEverythingIsListed() throws Exception {
    Response all = page(Map.of());
    assertThat(items(all), is(TAGS));
    assertThat(read(all).path("name").asText(), is("repo/app"));
  }

  @Test
  public void zeroAndInvalidPageSizes() throws Exception {
    assertThat(items(page(Map.of("n", "0"))), is(List.of()));
    assertThat(page(Map.of("n", "x")).getStatus().getCode(), is(400));
  }

  @Test
  public void clientNamesCarryTheRepositoryOnlyWithPathRouting() {
    assertThat(DockerResponses.clientName("/v2/repo", "app"), is("repo/app"));
    assertThat(DockerResponses.clientName("/v2", "app"), is("app"));
    assertThat(DockerResponses.clientName("/repository/repo/v2", "app"), is("app"));
  }

  @Test
  public void errorsFollowTheDistributionSpec() throws Exception {
    Response error = DockerResponses.error(404, "MANIFEST_UNKNOWN", "manifest unknown");
    assertThat(error.getStatus().getCode(), is(404));
    assertThat(error.getHeaders().get(DockerResponses.API_VERSION_HEADER), is("registry/2.0"));
    assertThat(read(error).path("errors").get(0).path("code").asText(), is("MANIFEST_UNKNOWN"));
  }

  private static Response page(final Map<String, String> parameters) {
    Request.Builder request = new Request.Builder().action("GET").path("/v2/app/tags/list");
    parameters.forEach(request::parameter);
    return DockerResponses.page(request.build(), "/v2/app/tags/list", "tags", TAGS, Map.of("name", "repo/app"));
  }

  private static List<String> items(final Response response) throws Exception {
    return DockerResponses.MAPPER.convertValue(read(response).path("tags"),
        DockerResponses.MAPPER.getTypeFactory().constructCollectionType(List.class, String.class));
  }

  private static JsonNode read(final Response response) throws Exception {
    try (InputStream in = response.getPayload().openInputStream()) {
      return DockerResponses.MAPPER.readTree(in);
    }
  }
}
