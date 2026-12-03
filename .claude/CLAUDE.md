# CLAUDE.md

Guidance for Claude Code in this repository.

## What this is

`io.descoped.config:dynamic-configuration`, JPMS module `io.descoped.dynamic.config`: a layered, immutable
configuration library for Java services. Owned by Descoped; designed here, after no other configuration library.
`README.md` is the user documentation and must stay true when behaviour changes.

## Invariants (never violate)

- **Java 17 baseline** (`maven.compiler.release` 17): every class file is Java 17 whatever JDK builds it. CI builds
  and tests on JDK 17 only, in one job (`ci.yml`); newer JDKs run the same bytecode.
- **JPMS first.** Exported: `io.descoped.config` only (`DynamicConfiguration` with its `Builder`,
  `ConfigurationSource`, `ConfigurationException`). Everything else lives in `io.descoped.config.internal`, which is
  never exported. No deep reflection; users never need `opens`. Record binding uses public reflection only.
- **One runtime dependency: `slf4j-api`** (`requires`, not `requires transitive`; no slf4j type in the API). Adding a
  runtime dependency is the owner's decision. JSpecify is an optional dependency (annotations only, Maven `optional`,
  `requires static org.jspecify`, never `transitive`; owner's decision 2026-12-03): only this build needs it, a user
  never does, and no behaviour may depend on its annotations (the standard: `~/.dossier/general/kotlin-nullness.md`).
  SnakeYAML Engine is optional (Maven `optional`, `requires static org.snakeyaml.engine`; owner's decision
  2026-12-02): it reads `.yaml`, `.yml` and `.json` files, only `internal.YamlReader` uses it, only after
  `internal.YamlSupport` found it, and no SnakeYAML type is in the API. Without it, everything but YAML and JSON works.
- **Untrusted input.** Configuration may come from sources the application does not control: no input may exhaust
  the stack or memory. References nest at most 32 deep, resolve to at most 1 Mi characters each and add at most 4 Mi
  in all; YAML nests at most 32 deep, also through aliases, and its aliases expand a file to at most SnakeYAML's input
  limit, every node visited counted. Each is a problem naming the key or file,
  reported like every other.
- **Java first: `null` means "not there"** (owner's decision 2026-12-03, as Kim's 0.x API had it). No public method
  throws `NullPointerException` (`NullMeansNotThereTest`): a `null` key is a key no source defines, a `null` default
  is returned as it is, a `null` given to the builder or returned by a `ConfigurationSource` is not there. A
  converter's `null` for a value that is there is an error, as a malformed value is (a default never covers it).
  What cannot be "not there" (a `null` converter, enum type or record class, `requiredFile(null)`) is a
  `ConfigurationException`. Never add `requireNonNull` to the API.
- **Null-marked API, for Kotlin.** `io.descoped.config` is `@NullMarked`; `@Nullable` marks what Kotlin may pass as
  `null` without losing anything (the builder's inputs). Keys and defaults stay non-null in the annotations, so Kotlin
  keeps non-null return types; Java may still pass `null` there. No behaviour changes for Java developers because of
  Kotlin (owner, 2026-12-03); a change that benefits Kotlin developers without affecting Java developers is fine. Only
  the API is tuned for Kotlin: the implementation (`Snapshot`, `RecordBinder`, `@NullUnmarked` although they share
  the package, and `internal`) is never changed for nullness, by Kotlin or by SonarCloud.
- **Always the latest stable version** of every library, plugin and action. Pre-releases only on request. Old and
  outdated code and configuration is removed, not carried along.
- **Immutable snapshot.** `build()` resolves everything once; reads never touch files, the environment or system
  properties. `reload()` returns a new snapshot.
- **Overrides never add keys.** Environment variables (MicroProfile Config name mapping) and system properties only
  override keys other sources define.
- **Secrets.** No configuration value is ever logged, at any level. Secret values are masked as `****` in
  `describe()`, `toString()` and exception messages, and never reach an exception's cause chain (parser messages quote
  their input). Values from secret sources are taken literally, never interpolated.
- **Errors name the key and its source**, including reference errors and unreadable files (malformed UTF-8 or
  escapes fail, never replaced silently). A default covers a missing value, never a malformed one.
- `DynamicConfiguration` is sealed; its only implementation is the package-private `Snapshot` in the same package
  (a sealed type on the class path requires its permitted subclasses in the same package).
- **Publishing.** Releases only by the owner, to Maven Central; SNAPSHOTs only from CI to maven.descoped.io. Never
  add `<distributionManagement>`, and no AWS account ID or CodeArtifact endpoint in any public file (POM, workflow,
  deployed POM, CI log). How: [releasing](../docs/releasing.md).

## Commands

```sh
./mvnw verify                       # compile with -Xlint:all, tests on the module path (JUnit 6)
./mvnw verify javadoc:javadoc       # plus Javadoc with doclint, warnings fail the build
src/it/consumer/run.sh              # after package: a separate named module uses the jar, module and class path
./mvnw verify -P coverage           # JaCoCo report in target/site/jacoco
./mvnw install                      # the current SNAPSHOT into ~/.m2 for local consumers
gh workflow run ci.yml --ref <branch>  # publishes X.Y.Z-<branch>-SNAPSHOT to maven.descoped.io
```

Always `./mvnw`, never a system `mvn`, so every build uses the same Maven.

## Maven Wrapper

`.mvn/wrapper/maven-wrapper.properties` pins Maven (script-only wrapper, no jar in the repository) and its
`distributionSha256Sum`. When Maven is bumped (Renovate opens the PR but does not update the checksum):

1. Download `apache-maven-<version>-bin.zip` and check it against Apache's `.sha512` from downloads.apache.org.
2. Put its SHA-256 (`shasum -a 256`) in `distributionSha256Sum`.
3. `./mvnw -v` must print the new version.

`.mvn/maven.config` passes `-Dmaven.repository.credentialScope=id` to every build (CI, by hand, the release
checkout). Maven 3.10 binds a server's credentials to the hosts it knows for that id, and `central` is also Maven
Central's id; without the flag no token reaches `central.sonatype.com` and a deploy fails with 401.

## Reproducible builds

`project.build.outputTimestamp` in the POM makes builds reproducible; the release plugin updates it, never edit it by
hand. `.gitattributes` keeps every text file LF on any OS, so the sources jar is the same everywhere.
`./mvnw artifact:check-buildplan -P central` checks the plugins for known reproducibility issues.

Tests run with slf4j-simple at DEBUG writing to `target/test-slf4j.log`; `SecretsTest` asserts no value reaches it.
The tests are a module of their own, `open module io.descoped.dynamic.config.test` (`src/test/java/module-info.java`),
in package `io.descoped.config.test`, and use only the public API, as an application does: no POM flags or profiles,
and they pass in IntelliJ as well as in Maven. It also `requires` SnakeYAML and slf4j-simple, because an IDE puts on
the module path only what the test module reaches. Never put tests in `io.descoped.config` (a split package). The
environment and system properties are injected with `withEnvironment(..)` and `withSystemProperties(..)`.
