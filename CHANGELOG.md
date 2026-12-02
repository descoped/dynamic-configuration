# Changelog

<!-- One section per release, newest first, headed `## <version>` exactly (release.yml finds the notes by it and
     stops if the section is missing). Write it for users: what changed for them, and whether they need to do
     anything. Merge the section in a pull request before release:prepare, so the tag holds it. Each section names
     the JDK the release is built on. -->

## 3.0.3

- The API is null-marked ([JSpecify](https://jspecify.dev) `@NullMarked`; the only nullable parameter is
  `Builder.resource(URL)`). Kotlin sees non-null types instead of platform types, and a Kotlin call that passes `null`
  where the API takes none (`config.get("k", null)`) no longer compiles. JSpecify is annotations only and is not
  needed at run time.
- A converter passed to `get(key, converter)` or `get(key, converter, default)` that returns `null` now fails with a
  `ConfigurationException` naming the key and its source, instead of returning `null` into a non-null API.
- README: a Kotlin section.
- Release tags are now `v<version>` (this release: `v3.0.3`); earlier releases keep their tags.

## 3.0.2

Adds `Builder.strictEnvironment(prefix)`: like `environment(prefix)`, and `build()`/`reload()` fail naming every
environment variable with the prefix that matches no configuration key (names only, never values). Nothing existing
changes. Built on JDK 27.

## 3.0.1

Internal refactoring with no API or behaviour change. The first release built reproducibly (see README, Reproducible
builds). Built on JDK 27.

## 3.0.0

A clean break from 2.x: a modern, JPMS-first configuration library for Java 17+. Built on JDK 27.

- One immutable snapshot of layered sources (later wins): class path, `resource(URL)` for a module's own encapsulated
  resources, files, secret files (Kubernetes/Docker), values and custom sources.
- Environment variables (MicroProfile Config mapping) and system properties only override declared keys.
- Profiles, `${key:default}` references, strict typed getters, record binding, provenance and secret masking. No
  configuration value is ever logged.
- JPMS module `io.descoped.dynamic.config`; `slf4j-api` is the only runtime dependency.

Migrating from 2.x: see the table in the README. Java 11 users stay on 2.0.0.
