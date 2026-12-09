# Package Hub

Fork of Sonatype Nexus Repository OSS (`upstream` = github.com/sonatype/nexus-public). Name:
"Package Hub" in prose, UI and docs; `package-hub` only for the repository, directories and other
identifiers. Goal: track upstream releases, restore formats the OSS edition dropped, keep it
telemetry-free. Push to `origin` (github.com/ahaczewski/package-hub), never to `upstream`.

## Build

- JDK 25+ required by the enforcer (bytecode targets 21). Maven via `./mvnw`.
- `corepack yarn install` at the root before Maven (Yarn 4 workspaces, `.yarnrc.yml` forces the
  node-modules linker and disables install scripts; keep it that way).
- Full build: `./mvnw clean install`. `.mvn/maven.config` adds `-Dpublic`; never remove it: the
  `sonatype` profile activates when the `public` property is absent and runs spotless `apply`.
- One module: `./mvnw install -pl <path> -am` (drop `-am` once dependencies are installed).
  Worktrees share `~/.m2` and install the same version, so an assembly built with `-pl` may bundle
  another worktree's modules; build the assembly in the same reactor as the modules you test.
- Run: `public/selfhosted/assemblies/nexus-repository-core/target/assembly/bin/nexus run`; data in
  `.../target/sonatype-work/nexus3` (`admin.password`, `etc/nexus.properties` for
  `application-port`). Copy the assembly elsewhere before running a build that does `clean`.

## Layout

- `public/common/components/` - core modules; formats live in `formats/nexus-repository-<format>`.
- `public/selfhosted/assemblies/nexus-repository-core` - the runnable distribution; a format is
  shipped by adding it as a dependency here.
- `public/common/components/nexus-coreui-plugin`, `nexus-ui-plugin`, `nexus-rapture` - UI
  (React + legacy ExtJS). Many format UI pieces (e.g. PyPI recipes) already exist there.

## Conventions

- Spring, not Guice: components are found by classpath scan of `org.sonatype.nexus` (`@Component`
  or `@Named`), constructor `@Autowired`, `@Qualifier(<FORMAT>.NAME)` for format beans. Format
  content stores are registered by a `@Configuration` in `org.sonatype.nexus.bootstrap.<format>`
  returning a `FormatStoreSupport` subclass as a static `BeanDefinitionRegistryPostProcessor`
  (see raw, apt).
- Java only for new code (no Groovy). Tests: JUnit + Mockito, as in sibling modules.
- New files need the EPL license header used by their siblings (license plugin is strict).
- No telemetry, analytics, usage reporting or Sonatype-commercial-only features. Don't add any,
  and strip them from code brought in from upstream or history.
- Strip by deleting whole upstream files or feature directories, and list each in
  `.package-hub/stripped-paths`; keep edits to the files that stay to a few lines (an import, a
  route or menu entry) so release merges stay cheap.

## Upstream sync

Upstream release branches `release-<version>` form a linear history; `upstream/main` is stale.

1. `git fetch upstream --tags`
2. `git merge --no-commit upstream/release-<version>`, then `.package-hub/strip-upstream` to
   re-delete the stripped paths upstream touched; resolve the remaining conflicts keeping
   Package Hub changes. Upstream bumps the version only in its own modules: set the new version
   in the modules Package Hub added (formats, LDAP, OAuth2 and others) as well.
3. Check what the merge brings in for telemetry and for edition, licensing and commercial
   product hooks, strip them, then commit the merge:
   `git diff HEAD --stat -G 'telemetry|analytics|scarf|isCommunityEdition|isProFamily|PRO_FAMILY_EDITIONS|PRO_AND_COMMUNITY_EDITIONS|[Ee]ula|[Ll]icens|IqServer|[Ff]irewall|[Mm]alware|links\.sonatype\.com'`
4. Build and test (`./mvnw clean install`), smoke-run the assembly.
5. Push `main`, tag `v<version>-ph1` and push the tag. Do not push upstream's `release-*` tags.

Release tags are `v<upstream version>-ph<n>`, annotated: `n` starts at 1 for each upstream version
and counts the Package Hub releases made on it. Pushing one publishes the image `<upstream
version>-ph<n>`.

## CI

`.github/workflows/build.yml` builds and tests every push and pull request, and publishes
`ghcr.io/ahaczewski/package-hub` from `main` and release tags. A self-hosted Gitea keeps a pull
mirror; `.gitea/workflows` keeps it from running the workflow.
