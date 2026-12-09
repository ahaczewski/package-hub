# Package Hub

Package Hub is a community fork of the open source edition of Sonatype Nexus Repository
([sonatype/nexus-public](https://github.com/sonatype/nexus-public)). It tracks upstream releases
and brings back repository formats that the open source edition used to ship.

Package Hub is not affiliated with or endorsed by Sonatype, Inc. "Sonatype" and "Nexus" are
trademarks of Sonatype, Inc.

Differences from upstream:

- builds from a clean checkout (upstream release sources do not);
- no telemetry or usage analytics of any kind;
- no Community, Pro or Enterprise edition features, licensing, or front ends for Sonatype's
  commercial services (IQ Server, Repository Firewall, Repository Health Check);
- can store its data in PostgreSQL instead of the embedded H2 database;
- LDAP authentication and authorization, which upstream ships only as closed source, is built in;
- OpenID Connect sign-in and user tokens, which upstream reserves for its Pro edition, are built in;
- PyPI and npm repositories, which the open source edition dropped, are back;
- Docker repositories, which Sonatype never published the source of, are implemented anew.

## Supported formats

- Maven
- Raw
- APT
- PyPI (hosted, proxy and group; pip, uv and twine compatible)
- npm (hosted, proxy and group; npm, pnpm and yarn compatible, with `npm login` tokens from the
  "npm Bearer Token Realm" in Security > Realms; `npm audit` is not supported)
- Docker (hosted, proxy and group; Docker and OCI images, multi-platform indexes and OCI artifacts;
  see [Docker](#docker))

## Build requirements

- JDK 25 or later on `PATH` (or `JAVA_HOME`). Compiled code targets Java 21.
- Node.js 18.12 or later with corepack, for the root Yarn workspace install. Node.js 25 and later
  no longer bundle corepack: install it with `npm install -g corepack`. The Maven build downloads
  its own Node.js for the frontend modules.
- Docker, for the tests that start PostgreSQL and OpenLDAP containers.

Maven itself is provided by the `./mvnw` wrapper.

## Building

```shell
corepack enable
corepack yarn install
./mvnw clean install
```

Add `-DskipTests` for a faster build, or to build without Docker. `.mvn/maven.config` passes `-Dpublic`, which selects the open
source build profile.

## Running

With Docker, from the image that GitHub Actions publishes for every push to `main` (`latest`) and
every release (`3.98.1-01-ph1` for the tag `v3.98.1-01-ph1`), for amd64 and arm64:

```shell
docker run -d --name package-hub -p 8081:8081 -v package-hub-data:/nexus-data ghcr.io/ahaczewski/package-hub
docker exec package-hub cat /nexus-data/admin.password
```

Set JVM options with `-e INSTALL4J_ADD_VM_PARAMS="-Xms2g -Xmx2g"`. The image runs as uid 200 and also has the
`/opt/sonatype/nexus` and `/opt/sonatype/sonatype-work/nexus3` paths of `sonatype/nexus3`, so
setups written for that image work unchanged.

From a local build:

```shell
cd public/selfhosted/assemblies/nexus-repository-core/target/assembly
bin/nexus run
```

The server listens on port 8081 and keeps its data in
`public/selfhosted/assemblies/nexus-repository-core/target/sonatype-work`, including the initial
`admin` password in `nexus3/admin.password`. To use another port, put `application-port=<port>` in
`sonatype-work/nexus3/etc/nexus.properties`.

### Docker

Docker repositories speak the registry API (`/v2`) that `docker`, `buildx`, `crane`, `skopeo`
and `oras` use. Enable the "Docker Bearer Token Realm" in Security > Realms so clients can log in
with `docker login` and pull anonymously when anonymous access is on, unless the repository forces
basic authentication (which also refuses anonymous pulls). Clients reach a repository
in one of two ways:

- on the main port, with the repository name as the first part of the image name:
  `docker pull nexus.example.com/my-docker-group/alpine:3.20` (on by default);
- on a port of its own, set under Repository Connectors (`docker.httpPort` in the REST API):
  `docker pull nexus.example.com:8082/alpine:3.20`.

Clients talk plain HTTP only to `localhost`; anything else needs HTTPS (a reverse proxy, or an
HTTPS port after enabling HTTPS in Jetty) or an `insecure-registries` entry in the client.

- Push to hosted repositories; groups and proxies are read-only.
- A Docker Hub proxy uses `https://registry-1.docker.io` as its remote URL; other registries use
  their own URL (`https://ghcr.io`, `https://quay.io`). Remote credentials are used for the
  registry's token service.
- Blobs are shared by all images of a repository, so anyone who may pull one image of a repository
  can fetch any layer stored in it by digest. Keep images that need separate permissions in
  separate repositories.
- Deleting tags or images frees no space until the "Docker - Delete unused manifests, layers and
  incomplete uploads" task runs; the blob store then releases the space after the automatic
  "Cleanup unused docker blobs" task (an hour later at the earliest) and "Admin - Compact blob
  store".
- The V1 API, schema 1 manifests, subdomain routing and pushing through groups are not supported.

### PostgreSQL

By default all data lives in an embedded H2 database. To keep it in PostgreSQL instead, configure
the `nexus` data store in `sonatype-work/nexus3/etc/nexus.properties`:

```properties
nexus.datastore.nexus.jdbcUrl=jdbc:postgresql://db.example.com:5432/nexus
nexus.datastore.nexus.username=nexus
nexus.datastore.nexus.password=secret
nexus.datastore.nexus.maximumPoolSize=20
```

Each setting can also come from a `-D` JVM option with the same name, or from an environment
variable, which takes precedence: `NEXUS_DATASTORE_NEXUS_JDBCURL`, `NEXUS_DATASTORE_NEXUS_USERNAME`,
`NEXUS_DATASTORE_NEXUS_PASSWORD`, `NEXUS_DATASTORE_NEXUS_MAXIMUMPOOLSIZE`.
`$data-dir/etc/fabric/nexus-store.properties` with plain keys (`jdbcUrl=...`) is read as a last
resort, as Sonatype distributions do.

Optional settings:

- `schema`: a schema to use instead of the user's default; it must already exist.
- `advanced`: connection pool settings, one `name=value` per line, limited to `minimumIdle`,
  `connectionTimeout`, `idleTimeout`, `maxLifetime`, `keepaliveTime`, `validationTimeout`,
  `leakDetectionThreshold`, `initializationFailTimeout`, `autoCommit`, `transactionIsolation` and
  `poolName`; anything else stops the server from starting. PostgreSQL driver options such as
  `sslmode` or `socketTimeout` go into the JDBC URL instead
  (`jdbc:postgresql://db.example.com:5432/nexus?sslmode=verify-full`).

Notes:

- Create an empty database owned by the configured user before the first start; the tables, and
  the `pg_trgm` extension used by search, are created on first start.
- The connection pool holds `maximumPoolSize` connections (100 if unset), so keep it below the
  server's `max_connections`, which is 100 on a stock PostgreSQL.
- Switching an existing instance from H2 to PostgreSQL does not migrate its data.
- Clustering several nodes on one database is not supported.

### Proxying registries on a private network

New installations refuse remote URLs that resolve to private or local addresses. Allow the hosts you
need as an administrator (there is no settings page for this); the request replaces the whole list:

```sh
curl -u admin -X PUT -H 'Content-Type: application/json' \
  http://localhost:8081/service/rest/v1/security/ssrf-protection \
  -d '{"enabled": true, "allowedIPs": ["192.168.1.10"], "allowedDomains": ["npm.internal"]}'
```

`"enabled": false` allows every private address.

### LDAP

Add LDAP servers under Settings > Security > LDAP (or through
`/service/rest/v1/security/ldap`), then enable "LDAP Realm" in Settings > Security > Realms.
Servers are tried in the order listed; a server that keeps failing is skipped for its retry delay.
Users authenticate by binding as themselves, or by comparison with the password attribute when
one is configured (`{SHA}`, `{SSHA}`, `{SHA256}`, `{SSHA256}`, `{SHA512}`, `{SSHA512}`, `{MD5}`,
`{SMD5}` and plain values).

LDAP groups become roles when "Map LDAP groups as roles" is enabled, through static groups (a group
entry lists its members) or dynamic groups (a user entry lists its groups in `memberOf`). Give a
group privileges by creating a role with the LDAP group as its external mapping, or assign Package
Hub roles to LDAP users on the Users page with source LDAP. LDAP credentials work for the UI, the
REST API and package clients (basic auth, `npm login`).

A group whose name equals the id of any Package Hub role grants that role, `nx-admin` included, so
whoever manages groups in the directory can make administrators. The same holds for the groups an
OpenID Connect provider reports.

For `ldaps` with a certificate the JVM does not trust, add the certificate to the Package Hub trust
store and enable the trust store option on the LDAP server. The server certificate has to match the
configured host name. User lookups and group lists are cached for 10 minutes
(`nexus.ldap.cache.ttlSeconds`); "Clear cache" drops them. After a password change the old password
can keep working for 2 minutes (`nexus.shiro.cache.defaultTimeToLive`). The verify actions need the LDAP create
or update privilege, and update when they use a saved server's stored system password, since that
account can usually read the whole directory.

### OpenID Connect

Package Hub signs users in through an OpenID Connect provider (Keycloak, Entra ID, Okta, Google,
...) with the authorization code flow and PKCE. Register a confidential client at the provider with
the redirect URI `<base URL>/oidc/callback`, then fill in Settings > Security > OAuth 2.0: client
id and secret, the provider's issuer and its authorization, token and JWKS URLs (from its
`.well-known/openid-configuration`), optionally its end-session URL, and which ID token claims
hold the username, names, email and groups. Enable "OAuth 2.0 Realm" in Security > Realms; the
sign-in page then offers single sign-on next to the local login.

Users are created on their first sign-in with source OAuth2. The values of the groups claim become
roles: create a role with the group name as its external mapping (source OAuth2) to give a group
privileges. "Exact match claims" admit only users whose ID token carries the given values. Signing
out also signs out of the provider when its end-session URL is set. The client secret is stored
encrypted and never returned by the API.

ID tokens are checked for their signature (keys from the JWKS URL, refetched when the provider
rotates them, or pasted JWKS), algorithm, issuer, audience, nonce and expiry. Calls to the provider
use the outbound HTTP settings (System > HTTP: proxy, timeouts) like proxy repositories do.

### User tokens

Package clients cannot sign in through a browser, so users who sign in through OpenID Connect (or
anyone else who prefers not to store their password) use a user token instead: a generated name
code and pass code that work as username and password with basic auth (`curl -u`, `.npmrc`
`_auth`, pip and twine, Maven `settings.xml`, `docker login`, `npm login`). Enable them in Settings >
Security > User Tokens, optionally with an expiry and "Protect content", which refuses passwords
on `/repository/` so that only tokens reach repository content. Users need the
`nx-usertoken-current` privilege to create, show and reset their token under their user account
menu > User Token; administrators reset other users' tokens from the Users page.

Resetting a token also revokes the user's npm and Docker tokens. Tokens are stored
encrypted (not hashed), since the UI can show an existing token again. Package Hub does not learn
when a user leaves the OpenID Connect provider, and the npm and Docker tokens a user obtained do not
expire with their user token: reset the user's token when offboarding.

"Protect content" does not apply to browser sessions, so links in the UI keep working after a
password sign-in.

## Tracking upstream

Upstream publishes each release as a `release-<version>` branch and tag; the release branches form
one linear history. `main` merges each release and carries Package Hub changes on top, and every
synced release is tagged `v<version>` (for example `v3.98.1-01`).

Package Hub deletes upstream telemetry and commercial-edition code outright and lists what it
deleted in `.package-hub/stripped-paths`. After merging a release, `.package-hub/strip-upstream`
deletes those paths again wherever the release changed or added files under them.

```shell
git fetch upstream --tags
git merge --no-commit upstream/release-<version>
.package-hub/strip-upstream
```

## License

Eclipse Public License 1.0, see [LICENSE.txt](LICENSE.txt).
