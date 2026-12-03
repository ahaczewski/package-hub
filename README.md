# Package Hub

Package Hub is a community fork of the open source edition of Sonatype Nexus Repository
([sonatype/nexus-public](https://github.com/sonatype/nexus-public)). It tracks upstream releases
and brings back repository formats that the open source edition used to ship.

Package Hub is not affiliated with or endorsed by Sonatype, Inc. "Sonatype" and "Nexus" are
trademarks of Sonatype, Inc.

Differences from upstream:

- builds from a clean checkout (upstream release sources do not);
- no telemetry or usage analytics of any kind.

## Supported formats

- Maven
- Raw
- APT

## Build requirements

- JDK 25 or later on `PATH` (or `JAVA_HOME`). Compiled code targets Java 21.
- Node.js 18.12 or later with corepack, for the root Yarn workspace install. Node.js 25 and later
  no longer bundle corepack: install it with `npm install -g corepack`. The Maven build downloads
  its own Node.js for the frontend modules.
- Docker, for the tests that start a PostgreSQL container.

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

```shell
cd public/selfhosted/assemblies/nexus-repository-core/target/assembly
bin/nexus run
```

The server listens on port 8081 and keeps its data in
`public/selfhosted/assemblies/nexus-repository-core/target/sonatype-work`, including the initial
`admin` password in `nexus3/admin.password`. To use another port, put `application-port=<port>` in
`sonatype-work/nexus3/etc/nexus.properties`.

## Tracking upstream

Upstream publishes each release as a `release-<version>` branch and tag; the release branches form
one linear history. `main` merges each release and carries Package Hub changes on top, and every
synced release is tagged `v<version>` (for example `v3.98.1-01`).

```shell
git fetch upstream --tags
git merge upstream/release-<version>
```

## License

Eclipse Public License 1.0, see [LICENSE.txt](LICENSE.txt).
