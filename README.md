# Dynamic Configuration

![Build Status](https://img.shields.io/github/actions/workflow/status/descoped/dynamic-configuration/ci.yml)
![Latest Tag](https://img.shields.io/github/v/tag/descoped/dynamic-configuration)
![Renovate](https://img.shields.io/badge/renovate-enabled-brightgreen.svg)
[![Quality Gate Status](https://sonarcloud.io/api/project_badges/measure?project=descoped_dynamic-configuration&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=descoped_dynamic-configuration) [![Coverage](https://sonarcloud.io/api/project_badges/measure?project=descoped_dynamic-configuration&metric=coverage)](https://sonarcloud.io/summary/new_code?id=descoped_dynamic-configuration)
[![Snyk Security Score](https://snyk.io/test/github/descoped/dynamic-configuration/badge.svg)](https://snyk.io/test/github/descoped/dynamic-configuration)

Layered, immutable application configuration for Java 17+, built for services that run in containers and on the
module path.

- **Layered sources, later wins:** properties, YAML or JSON from the class path, from your own module, from files;
  secret files; environment variables; system properties; values from code; your own sources.
- **Twelve-factor overrides:** environment variables and system properties only override keys you declared, using the
  MicroProfile Config naming rule (`server.context-path` ← `SERVER_CONTEXT_PATH`).
- **Secrets as files:** one file per key, as Kubernetes and Docker mount them. Secrets are masked everywhere and no
  value is ever logged.
- **Profiles and references:** `application-test.properties` on top of `application.properties`, and
  `${key:default}` inside values.
- **Typed access that fails clearly:** numbers, booleans, `Duration`, enums, lists, any type via a converter, and
  binding to records. Errors name the key and where its value came from.
- **Immutable and thread-safe:** resolved once; `reload()` gives you a new snapshot.
- **A real JPMS module** (`io.descoped.dynamic.config`) whose only runtime dependency is `slf4j-api`. SnakeYAML Engine
  is optional, for YAML and JSON files (see [YAML and JSON](#yaml-and-json)). JSpecify's nullness annotations are in the
  class files; their jar is not a dependency of yours.
- **Java first, `null` means "not there":** a `null` key is a key no source defines, a `null` default is returned as
  it is, and a `null` given to the builder adds nothing. Nothing throws `NullPointerException` (see
  [Null](#null-means-not-there)).
- **Null-marked for Kotlin:** the API is `@NullMarked` ([JSpecify](https://jspecify.dev)), so Kotlin sees real types,
  not platform types (see [Kotlin](#kotlin)).

## Usage

```xml
<dependency>
    <groupId>io.descoped.config</groupId>
    <artifactId>dynamic-configuration</artifactId>
    <version>3.2.0</version>
</dependency>
```

```java
module com.acme.app {
    requires io.descoped.dynamic.config;
    exports com.acme.app.config to io.descoped.dynamic.config;   // only if you bind records from this package
}
```

```properties
# application.properties
server.host=0.0.0.0
server.port=8080
server.idle-timeout=30s
db.host=localhost
db.url=jdbc:postgresql://${db.host}/app
db.password=
```

```java
DynamicConfiguration config = DynamicConfiguration.builder()
        .classpath("application.properties")             // + application-<profile>.properties
        .file(Path.of("local_override.properties"))       // optional
        .directory(Path.of("/run/secrets"))               // optional, one file per key
        .environment()                                    // SERVER_PORT=9090, DB_HOST=db override declared keys
        .systemProperties()                               // -Dserver.port=9090 overrides server.port
        .build();

int port = config.getInt("server.port");
Duration idle = config.getDuration("server.idle-timeout");

// package com.acme.app.config;
// public record Server(String host, int port, Duration idleTimeout) {}
Server server = config.bind("server", Server.class);
```

## Sources

Sources are applied in the order you add them; a later source wins.

| Method | Reads | Missing |
|---|---|---|
| `classpath(name)` | The first match on the class path, via the thread context class loader | skipped |
| `resource(url)` | A URL your code looked up, e.g. `App.class.getResource("app.properties")` | skipped (also `null`) |
| `file(path)` / `requiredFile(path)` | A file, relative to the working directory | skipped / fails |
| `directory(path)` | One key per regular, non-hidden file; content is the value (one trailing line break removed); all secret | skipped |
| `environment()` / `environment(prefix)` | Overrides declared keys only | |
| `strictEnvironment(prefix)` | Same, and fails on a prefixed variable that matches no key | |
| `systemProperties()` / `systemProperties(prefix)` | Overrides declared keys only | |
| `values(map)` / `value(key, value)` | Values from code | |
| `source(ConfigurationSource)` | Your own source: a vault, a remote store, ... | |

`classpath`, `resource` and `file` read the format the name gives: `.yaml` and `.yml` are YAML, `.json` is JSON (see
[YAML and JSON](#yaml-and-json)), anything else is properties. Every file is read as UTF-8 and keeps its order. A file
that is not valid UTF-8, or has a malformed `\uXXXX` escape, fails `build()` with an error naming the file; nothing is
replaced silently. (2.x files in ISO-8859-1 must be converted to UTF-8.)

**Modules.** Resource lookup in named modules is caller-sensitive. `classpath(name)` sees resources outside packages
(such as `application.properties` at the root of your jar) and in open packages. For a resource inside one of your own
encapsulated packages, look it up yourself and pass the URL: `resource(App.class.getResource("app.properties"))`. No
`opens` is needed.

### YAML and JSON

Add SnakeYAML Engine (YAML 1.2, which includes JSON; no dependencies of its own) to read `.yaml`, `.yml` and `.json`
files. It is optional: without it nothing changes for properties, and `build()` fails naming the dependency when it
finds such a file.

```xml
<dependency>
    <groupId>org.snakeyaml</groupId>
    <artifactId>snakeyaml-engine</artifactId>
    <version>3.2</version>
</dependency>
```

On the module path, also `requires org.snakeyaml.engine;` in your `module-info` (the library requires it `static`,
so it is loaded only when an application asks for it).

A YAML or JSON file gives the same flat keys as a properties file, so getters, `bind`, references, profiles
(`application-dev.yaml`), environment overrides and secrets work the same way:

```yaml
server:
  host: localhost          # server.host=localhost
  port: 8080               # server.port=8080
  tags: [a, b]             # server.tags=a,b            getList: "a", "b"
  names: ["Smith, J", x]   # server.names=Smith\, J,x   getList: "Smith, J", "x"
  replicas:
    - host: one            # server.replicas[0].host=one
    - host: two            # server.replicas[1].host=two
  password: ~              # server.password=  (declared, so MYAPP_SERVER_PASSWORD can override it)
```

- Values are the text as written: `0x1F`, `1e3` and `yes` stay as they are, and `getBoolean` accepts only `true` and
  `false`, as for properties. Tags (`!!int`) are ignored. A plain null (`~`, `null`, nothing) and an empty list (`[]`)
  are the empty string, so the key is declared; an empty mapping (`{}`) declares no key.
- Anchors and aliases are allowed.
- Not supported, and `build()` fails naming the file, line and column: the same key twice (also `a.b` written both
  nested and flat), more than one document (`---`), merge keys (`<<`), a key that is a mapping or a list, an empty
  key, and a document that is not a mapping.
- Configuration may come from sources you don't control, so nesting deeper than 32 levels (also through aliases),
  and aliases that expand a file beyond 3 Mi characters, fail too, instead of exhausting the stack or memory. Errors
  never quote the content.

### Environment variables

For key `k` the first variable that exists is used: `k`; `k` with every non-alphanumeric character replaced by `_`;
the same in upper case. With `environment("MYAPP_")` the prefix goes in front of each name. Environment variables and
system properties never add keys, so only what you declared is configurable: to let `DB_HOST` set the host, declare
`db.host` in a file. If two keys map to the same variable (`a.b` and `a-b`) and it is set, `build()` fails.

Without a prefix, every variable a container already has can override a key of the same name: a key `home`, `user`,
`path` or `lang` is overridden by `HOME`, `USER`, `PATH` or `LANG`. Prefer a prefix, `environment("MYAPP_")`, unless
your keys are all namespaced (`server.port`, `db.url`).

Since a variable never adds a key, a mistyped one (`MYAPP_SERVER_PROT`) is ignored. `strictEnvironment("MYAPP_")`
(since 3.0.2) reads variables like `environment("MYAPP_")`, and `build()` (and `reload()`) fails naming every variable
with the prefix that matches no key (names only, never values). It needs a prefix, and every variable with that prefix
counts, so choose one that nothing else reads: `CONFIG_` would catch `CONFIG_PROFILES`, and `APP_` would catch the
variables of a second `environment("APP_DB_")`.

To test overrides, give the builder the variables and properties to read instead of the process's own:
`withEnvironment(Map.of("MYAPP_SERVER_PORT", "9090"))` and `withSystemProperties(Map.of(...))`. They are read at
`build()` and at every `reload()`.

### Profiles

`profiles("test")` adds `application-test.properties` right after `application.properties`, and the same for every
`classpath`, `resource` and `file` source. Without `profiles(..)`, the profiles come from system property
`config.profiles`, else environment variable `CONFIG_PROFILES` (comma-separated). `profiles()` with no names turns
them off explicitly.

### References

`${key}` and `${key:default}` are resolved once, against the final layered values; defaults may nest. `$${` is a
literal `${`. A missing reference without a default, or a cycle, fails `build()` and lists every problem with the key
and its source. So do references nested more than 32 deep (a chain of keys and defaults inside defaults count
alike), a value that would resolve to more than 1 Mi characters, and references that together add more than 4 Mi
characters: input from a source you don't control can't exhaust the stack or memory.

Values from secret sources (`directory(..)`, and a `ConfigurationSource` whose `secret()` is true) are taken
literally: a generated password containing `${` is never parsed. Other values can still reference them,
`dsn=user:${db.password}`, and become secret themselves.

## Reading

| Method | |
|---|---|
| `find(key)` | `Optional<String>` |
| `get(key)`, `get(key, default)` | `String` |
| `getInt`, `getLong`, `getDouble`, `getBoolean` | strict; booleans are `true`/`false` only |
| `getDuration` | `PT30S`, `500ms`, `30s`, `5m`, `2h`, `1d` |
| `getEnum(key, Type.class)` | case-insensitive, `-` reads as `_` |
| `getList(key)` | comma-separated, trimmed; `\,` is a comma inside an item |
| `get(key, URI::create)` | any type through a converter |
| `bind(prefix, Record.class)` | `idleTimeout` reads `idle-timeout`, then `idleTimeout`; nested records and `Optional` supported |
| `subset(prefix)` | the keys under a prefix, prefix removed |
| `asMap()` | all values, unmodifiable, in source order |

Every getter without a default throws `ConfigurationException` when the key is missing. A malformed value always
throws, even with a default: defaults cover *missing*, never *wrong*.

## Diagnostics and secrets

- `sourceOf(key)` tells where a value came from: `env SERVER_PORT`, `file /app/local_override.properties`,
  `classpath jar:file:/app/app.jar!/application.properties`.
- `describe()` (and `toString()`) lists every key, value and source, with secrets shown as `****`.
- Errors never quote a secret: a malformed secret is reported with the key, its source and the exception type only,
  with no cause attached, because parser messages (`For input string: "..."`) repeat their input.
- Secret keys: everything from `directory(..)`; keys whose last segment contains `password`, `passwd`, `secret`,
  `token`, `credential`, `private-key` or `api-key`; keys passed to `builder.secret(..)`; and any value that
  references a secret.
- Logging is slf4j at DEBUG: which sources were loaded and how many keys each had, which were not found, which keys
  were overridden. Values are never logged.

## Null means "not there"

The library is Java first: `null` means "not there", as in `Map.get` and `System.getProperty`, and nothing throws
`NullPointerException`. A missing value is still an error where one is required: `get(key)` without a default throws
`ConfigurationException` naming the key and the sources it looked in.

| From Java | Result |
|---|---|
| `find(null)`, `sourceOf(null)` | empty |
| `get(null)`, `getInt(null)`, ... | `ConfigurationException`: missing key |
| `get(null, "x")`, `get("missing", null)` | `"x"`; `null` (a `null` default is returned as it is) |
| a converter that returns `null` for a value that is there | `ConfigurationException`, also with a default: a default covers a missing value, never a wrong one |
| `subset(null)`, `bind(null, Server.class)` | no keys: an empty subset; `bind` reports the missing keys |
| `value("k", null)`, `values(map)` with `null` entries, `file(null)`, `directory(null)`, `classpath(null)`, `resource(null)`, `source(null)` | nothing added |
| `environment(null)`, `systemProperties(null)` | no prefix |
| a `ConfigurationSource` that returns `null`, or `null` keys or values | those keys are not there |
| `getEnum(key, null)`, `get(key, null converter)`, `bind(prefix, null)`, `requiredFile(null)` | `ConfigurationException`: nothing could be returned or read |

`get(key)` is the only way to say a key is required; `find(key)` is the way to say it may be missing.

## Kotlin

The library is written in Java and used from Kotlin as it is. The API is `@NullMarked`
([JSpecify](https://jspecify.dev); Kotlin reads the annotations from the class files, no jar needed), so Kotlin sees
`String`, not `String!`, and the compiler rejects a `null` where the API takes none (Kotlin 2.1 and newer; older
versions warn unless compiled with `-Xjspecify-annotations=strict`). This needs no JSpecify dependency in your project;
add one only to use its annotations in your own code. A converter that returns `null` fails at the read, naming the
key.

```kotlin
val config = DynamicConfiguration.builder()
    .classpath("application.properties")
    .environment("MYAPP_")
    .build()

val host: String = config["server.host"]                 // Java's get(key) is Kotlin's index operator
val mode = config["server.mode", "fast"]                  // with a default
val home = config["server.home", URI::create]             // any type through a converter
val port = config.getInt("server.port", 8080)
val proxy: String? = config.find("server.proxy").getOrNull()   // kotlin.jvm.optionals.getOrNull
```

The builder takes `null` where it means "not there" (`.value("k", maybe)` with a `String?` adds nothing when it is
`null`), and a `ConfigurationSource` written in Kotlin may return `null` from `name()` (named by its class) or `load()`
(no keys).

Binding needs a record, which in Kotlin is a `@JvmRecord data class` (JVM target 16 or newer):

```kotlin
@JvmRecord
data class Server(val host: String, val port: Int, val timeout: Duration, val proxy: Optional<URI>)

val server = config.bind("server", Server::class.java)
```

- A plain `data class` is not a record ("is not a record").
- Default arguments (`val port: Int = 8080`) and nullable properties (`val proxy: URI?`) do not make a component
  optional: a missing key fails ("missing key"). Use `Optional<T>` for an optional component, or a typed getter with a
  default.
- Durations are `java.time.Duration`; `kotlin.time.Duration` compiles to a `long` and does not bind.
- A reified extension function saves the `::class.java`:

  ```kotlin
  inline fun <reified R : Record> DynamicConfiguration.bind(prefix: String): R = bind(prefix, R::class.java)

  val server: Server = config.bind("server")
  ```

## Migrating from 2.x

3.0.0 is a clean break. 2.0.0 stays on Maven Central for Java 11.

| 2.x | 3.0 |
|---|---|
| `new StoreBasedDynamicConfiguration.Builder()` | `DynamicConfiguration.builder()` |
| `propertiesResource(path)` (class path, every match, last wins; then a file with the same path) | `classpath(name)` (first match) and/or `file(Path)` |
| `environment(prefix)` (adds every variable, raw names) | `environment(prefix)` overrides declared keys only, MicroProfile mapping |
| `systemProperties()` (adds every property) | `systemProperties()` overrides declared keys only |
| `values("k1", "v1", "k2", "v2")` | `values(Map.of(...))` or `value(k, v)` |
| `evaluateToString(key)` (null when missing) | `find(key)` or `get(key)` |
| `evaluateToInt(key)` | `getInt(key)` |
| `evaluateToBoolean(key)` (false for anything but "true") | `getBoolean(key)` (strict) |
| values read live on every call | one immutable snapshot; `reload()` for a new one |
| Java 11, no dependencies | Java 17, `slf4j-api` |

## Snapshots

SNAPSHOTs are published to Descoped's public SNAPSHOT repository, https://maven.descoped.io/, never to Maven Central:
every change merged to `master` as `X.Y.Z-SNAPSHOT` (the next version, for example `3.2.1-SNAPSHOT`), from `master`
only. Depend on `X.Y.Z-SNAPSHOT`, never on a timestamped build: builds older than the newest are deleted after 14 days.
Put the `<repository>` element below in your POM's `<repositories>`, or the whole profile in your
`~/.m2/settings.xml`:

```xml
<profiles>
    <profile>
        <id>descoped-snapshots-public</id>
        <repositories>
            <repository>
                <id>descoped-snapshots-public</id>
                <url>https://maven.descoped.io/</url>
                <releases>
                    <enabled>false</enabled>
                </releases>
            </repository>
        </repositories>
    </profile>
</profiles>
<!-- activeProfiles, not activeByDefault: activeByDefault turns off whenever another profile is activated with -P. -->
<activeProfiles>
    <activeProfile>descoped-snapshots-public</activeProfile>
</activeProfiles>
```

Never give it the id `descoped-snapshots`: in CI that server holds the publishing token.

## Building

```bash
./mvnw verify                 # tests on the module path
src/it/consumer/run.sh        # a separate named module uses the jar, on module and class path
```

`./mvnw` is the Maven Wrapper: it downloads the Maven version pinned in `.mvn/wrapper/maven-wrapper.properties` and
checks it against the SHA-256 recorded there. Java 17 or newer is needed to build.

### Reproducible builds

Builds are reproducible: the same tag gives byte-for-byte the same jar, sources jar and Javadoc jar. To check a
release against Maven Central:

```bash
git checkout v3.2.0 && ./mvnw -P central package -DskipTests     # tags before 3.1.0 have no v: 3.0.1, 3.0.2
shasum -a 1 target/*.jar
```

Build with the JDK the release was built on: JDK 27 from 3.2.1 on (the `Release` workflow's run names the exact
one), and for earlier releases the JDK their `CHANGELOG.md` section names (its major version is `Build-Jdk-Spec` in
the released jar's `META-INF/MANIFEST.MF`). Then compare with the `.sha1` files next to each jar on
`repo1.maven.org`.
The `.asc` signatures cannot be reproduced; check them with `gpg --verify`. Releases before 3.0.1 were not built
reproducibly.

CI builds and tests every pull request on JDK 17, the baseline, in one job; every merge to `master` also runs coverage
and SonarCloud and publishes a SNAPSHOT to maven.descoped.io. Releases are signed and published to Maven Central by
the `Release` workflow: [docs/releasing.md](docs/releasing.md). What changed in each release: [CHANGELOG.md](CHANGELOG.md).
