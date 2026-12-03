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
package org.sonatype.nexus.ldap.internal;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import javax.annotation.Nullable;
import javax.naming.CommunicationException;
import javax.naming.NamingException;
import javax.naming.ServiceUnavailableException;
import javax.naming.directory.DirContext;

import org.sonatype.nexus.common.event.EventManager;
import org.sonatype.nexus.crypto.secrets.Secret;
import org.sonatype.nexus.ldap.internal.persist.LdapServer;
import org.sonatype.nexus.ldap.internal.persist.LdapServerStore;
import org.sonatype.nexus.ssl.TrustStore;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import static java.util.Objects.requireNonNull;

/**
 * Looks users and groups up in the configured LDAP servers, in their configured order.
 * <p>
 * A server that fails to answer {@code maxIncidentsCount} times in a row is skipped for {@code connectionRetryDelay}
 * seconds. Successful user lookups are cached until {@link #clearCache()} or {@code nexus.ldap.cache.ttlSeconds}.
 */
@Component
public class LdapManager
{
  private static final Logger log = LoggerFactory.getLogger(LdapManager.class);

  static final int LIST_LIMIT = 1000;

  private final LdapServerStore store;

  private final TrustStore trustStore;

  private final EventManager eventManager;

  // bumped by clearCache(); entries loaded under an older generation are ignored, so a lookup that raced with a
  // configuration change cannot republish what it read before the change
  private final AtomicLong generation = new AtomicLong();

  private final Cache<String, Cached<LdapUser>> users;

  private final Cache<String, Cached<Set<String>>> groups;

  private final Map<String, Incidents> incidents = new ConcurrentHashMap<>();

  private volatile Cached<List<LdapServer>> servers;

  private record Cached<T>(long generation, T value)
  {
  }

  @Autowired
  public LdapManager(
      final LdapServerStore store,
      @Lazy final TrustStore trustStore,
      final EventManager eventManager,
      @Value("${nexus.ldap.cache.ttlSeconds:600}") final long cacheTtlSeconds)
  {
    this.store = requireNonNull(store);
    this.trustStore = requireNonNull(trustStore);
    this.eventManager = requireNonNull(eventManager);
    this.users = CacheBuilder.newBuilder()
        .maximumSize(10_000)
        .expireAfterWrite(cacheTtlSeconds, TimeUnit.SECONDS)
        .build();
    this.groups = CacheBuilder.newBuilder().expireAfterWrite(cacheTtlSeconds, TimeUnit.SECONDS).build();
  }

  public List<LdapServer> servers() {
    long current = generation.get();
    Cached<List<LdapServer>> cached = servers;
    if (cached != null && cached.generation() == current) {
      return cached.value();
    }
    List<LdapServer> loaded = List.copyOf(store.browse());
    servers = new Cached<>(current, loaded);
    return loaded;
  }

  public boolean isConfigured() {
    return !servers().isEmpty();
  }

  /**
   * Forgets cached users and server definitions, and tells the realm to drop its caches.
   */
  public void clearCache() {
    generation.incrementAndGet();
    users.invalidateAll();
    groups.invalidateAll();
    incidents.clear();
    eventManager.post(new LdapCacheInvalidatedEvent());
  }

  /**
   * The user, or empty when no server knows it or no server could be asked.
   */
  public Optional<LdapUser> getUser(final String username) {
    try {
      return findUser(username);
    }
    catch (NamingException e) {
      return Optional.empty();
    }
  }

  /**
   * The user, or empty when every server answered that it does not know it.
   *
   * @throws NamingException when no server knew the user and at least one could not be asked, so the user may exist
   */
  public Optional<LdapUser> findUser(final String username) throws NamingException {
    if (username == null || username.isEmpty()) {
      return Optional.empty();
    }
    long current = generation.get();
    Cached<LdapUser> cached = users.getIfPresent(username);
    if (cached != null && cached.generation() == current) {
      return Optional.of(cached.value());
    }
    NamingException failure = unavailableServerFailure();
    for (LdapServer server : availableServers()) {
      try {
        Optional<LdapUser> user = withContext(server, (queries, context) -> queries.findUser(context, username));
        if (user.isPresent()) {
          users.put(username, new Cached<>(current, user.get()));
          return user;
        }
      }
      catch (NamingException e) {
        log.debug("User lookup of {} on LDAP server {} failed", username, server.getName(), e);
        failure = e;
      }
    }
    if (failure != null) {
      throw failure;
    }
    return Optional.empty();
  }

  /**
   * The user, when {@code password} is its password on the first server that knows the user; empty otherwise.
   *
   * @throws NamingException when no server that could know the user answered
   */
  public Optional<LdapUser> authenticate(final String username, final char[] password) throws NamingException {
    if (username == null || username.isEmpty() || password == null || password.length == 0) {
      return Optional.empty();
    }
    long current = generation.get();
    NamingException failure = unavailableServerFailure();
    for (LdapServer server : availableServers()) {
      try {
        Optional<Optional<LdapUser>> result = withContext(server, (queries, context) -> {
          Optional<LdapUser> user = queries.findUser(context, username);
          if (user.isEmpty()) {
            return Optional.empty();
          }
          return Optional.of(queries.checkPassword(context, user.get(), password) ? user : Optional.empty());
        });
        if (result.isPresent()) {
          result.get().ifPresent(user -> users.put(username, new Cached<>(current, user)));
          return result.get();
        }
      }
      catch (NamingException e) {
        log.warn("Authentication of {} against LDAP server {} failed: {}", username, server.getName(), e.toString());
        failure = e;
      }
    }
    if (failure != null) {
      throw failure;
    }
    return Optional.empty();
  }

  public Set<LdapUser> searchUsers(@Nullable final String prefix, final int limit) {
    Map<String, LdapUser> found = new LinkedHashMap<>();
    for (LdapServer server : availableServers()) {
      try {
        for (LdapUser user : withContext(server, (queries, context) -> queries.searchUsers(context, prefix, limit))) {
          found.putIfAbsent(user.username(), user);
        }
      }
      catch (NamingException e) {
        log.warn("User search on LDAP server {} failed: {}", server.getName(), e.toString());
      }
    }
    return new LinkedHashSet<>(new ArrayList<>(found.values()).subList(0, Math.min(limit, found.size())));
  }

  public Set<String> listGroups() {
    long current = generation.get();
    Cached<Set<String>> cached = this.groups.getIfPresent("");
    if (cached != null && cached.generation() == current) {
      return cached.value();
    }
    Set<String> groups = new LinkedHashSet<>();
    boolean complete = unavailableServerFailure() == null;
    for (LdapServer server : availableServers()) {
      try {
        groups.addAll(withContext(server, (queries, context) -> queries.listGroups(context, LIST_LIMIT)));
      }
      catch (NamingException e) {
        log.warn("Group listing on LDAP server {} failed: {}", server.getName(), e.toString());
        complete = false;
      }
    }
    if (complete) {
      this.groups.put("", new Cached<>(current, Set.copyOf(groups)));
    }
    return groups;
  }

  /**
   * Whether a server offers {@code group} as a role; unlike {@link #listGroups} not capped.
   */
  public boolean hasGroup(final String group) {
    for (LdapServer server : availableServers()) {
      try {
        if (withContext(server, (queries, context) -> queries.hasGroup(context, group))) {
          return true;
        }
      }
      catch (NamingException e) {
        log.warn("Group lookup on LDAP server {} failed: {}", server.getName(), e.toString());
      }
    }
    return false;
  }

  /**
   * Connects to {@code server} with its system credentials and closes the connection.
   */
  public void verifyConnection(final LdapServer server, @Nullable final char[] systemPassword)
      throws NamingException
  {
    queries(server, systemPassword).systemContext().close();
  }

  public List<LdapUser> verifyUserMapping(final LdapServer server, @Nullable final char[] systemPassword)
      throws NamingException
  {
    LdapQueries queries = queries(server, systemPassword);
    DirContext context = queries.systemContext();
    try {
      return queries.searchUsers(context, null, 20);
    }
    finally {
      context.close();
    }
  }

  public boolean verifyLogin(
      final LdapServer server,
      @Nullable final char[] systemPassword,
      final String username,
      final char[] password) throws NamingException
  {
    LdapQueries queries = queries(server, systemPassword);
    DirContext context = queries.systemContext();
    try {
      Optional<LdapUser> user = queries.findUser(context, username);
      return user.isPresent() && queries.checkPassword(context, user.get(), password);
    }
    finally {
      context.close();
    }
  }

  private interface Query<T>
  {
    T run(LdapQueries queries, DirContext context) throws NamingException;
  }

  private <T> T withContext(final LdapServer server, final Query<T> query) throws NamingException {
    try {
      LdapQueries queries = queries(server, decrypt(server.getAuthPasswordSecret()));
      DirContext context = queries.systemContext();
      try {
        T result = query.run(queries, context);
        incidents.remove(server.getName());
        return result;
      }
      finally {
        context.close();
      }
    }
    catch (CommunicationException | ServiceUnavailableException e) {
      incidents.computeIfAbsent(server.getName(), name -> new Incidents()).record(server);
      throw e;
    }
    catch (RuntimeException e) {
      // e.g. an undecryptable secret or a broken trust store; must not stop the other servers from being asked
      NamingException failure = new NamingException("LDAP server " + server.getName() + " is unusable: " + e);
      failure.setRootCause(e);
      throw failure;
    }
  }

  /**
   * A failure to report when a server is skipped for its retry delay, since its users cannot be told apart from
   * unknown users then.
   */
  @Nullable
  private NamingException unavailableServerFailure() {
    return servers().size() > availableServers().size()
        ? new ServiceUnavailableException("An LDAP server is waiting for its retry delay") : null;
  }

  private List<LdapServer> availableServers() {
    long now = System.currentTimeMillis();
    return servers().stream()
        .filter(server -> {
          Incidents serverIncidents = incidents.get(server.getName());
          return serverIncidents == null || serverIncidents.downUntil <= now;
        })
        .toList();
  }

  private LdapQueries queries(final LdapServer server, @Nullable final char[] systemPassword) {
    return new LdapQueries(server, systemPassword, () -> trustStore.getSSLContext().getSocketFactory());
  }

  @Nullable
  static char[] decrypt(@Nullable final Secret secret) {
    return secret == null ? null : secret.decrypt();
  }

  private static class Incidents
  {
    private int count;

    private volatile long downUntil;

    synchronized void record(final LdapServer server) {
      count++;
      if (server.getMaxIncidentsCount() > 0 && count >= server.getMaxIncidentsCount()) {
        downUntil = System.currentTimeMillis() + server.getConnectionRetryDelay() * 1000L;
        count = 0;
        log.warn("LDAP server {} is unreachable, not using it for {} seconds", server.getName(),
            server.getConnectionRetryDelay());
      }
    }
  }
}
