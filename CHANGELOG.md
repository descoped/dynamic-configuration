# Changelog

<!-- One section per release, newest first, headed `## <version>` exactly (release.yml finds the notes by it and
     stops if the section is missing). Write it for users: what changed for them, and whether they need to do
     anything. Merge the section in a pull request before release:prepare, so the tag holds it. Releases up to 3.2.0
     name the JDK they were built on; from 3.2.1 on the Release workflow builds on JDK 27 and its run names the exact
     one. Links are absolute
     (https://github.com/descoped/dynamic-configuration/blob/master/...): the section becomes the release page, where a
     relative link does not resolve. -->

## 3.2.0

Java first: `null` means "not there", and nothing throws `NullPointerException`. JSpecify is no longer a dependency of
yours. Built on JDK 27.0.1 (`openjdk version "27.0.1.0.3"`).

- `null` means "not there" everywhere, as `Map.get` and `System.getProperty` have it (see
  [Null means "not there"](https://github.com/descoped/dynamic-configuration/blob/master/README.md#null-means-not-there)
  in the README). Where 3.0 and 3.1 threw `NullPointerException`:
  - a `null` key is a key no source defines: `find(null)` and `sourceOf(null)` are empty, `get(null, "x")` is `"x"`,
    and `get(null)` throws the usual `ConfigurationException` for a missing key;
  - a `null` given to the builder adds nothing (`value("k", null)`, `file(null)`, `source(null)`, `null` entries in
    `values(map)`, ...); `environment(null)` and `systemProperties(null)` have no prefix;
  - `subset(null)` is empty and `bind(null, type)` reports the record's keys as missing;
  - a `null` converter, enum type or record class, and `requiredFile(null)`, throw `ConfigurationException`.
- A `null` default is returned as it is: `get(key, null)` is the value or `null`, as in 3.1.0.
- A `ConfigurationSource` that returns a `null` map, or entries with a `null` key or value, no longer fails the build:
  those keys are not there. A source whose `name()` is `null` is named by its class. Both methods are `@Nullable`
  now, so a Kotlin source may return `null` as well; one that returns non-null types compiles as before. Kotlin code
  that calls `name()` or `load()` itself now sees `String?` and `Map<String, String>?`.
- JSpecify is an optional dependency, and the module `requires static org.jspecify` (no longer `transitive`): it no
  longer comes into your build. A module of yours that requires `io.descoped.dynamic.config` and was built without
  JSpecify no longer fails with `module not found: org.jspecify`. If your own code uses JSpecify's annotations, declare
  the dependency yourself. Kotlin still sees the API's nullness: it reads the annotations from the class files.
- For Kotlin, nothing changes: the declared types are as in 3.1.0, and the compiler still refuses a `String?` where
  the API takes a `String`. The builder's inputs (including the names given to `profiles` and `secret`) are now
  `@Nullable`, so Kotlin may pass `null` there too.

## 3.1.0

YAML and JSON configuration files (opt-in), a null-marked API for Kotlin, and robustness against configuration from
sources you don't control. Built on JDK 27.0.1 (`openjdk version "27.0.1.0.3"`).

- The API is null-marked ([JSpecify](https://jspecify.dev) `@NullMarked`; the only nullable parameter is
  `Builder.resource(URL)`). Kotlin sees non-null types instead of platform types, and a Kotlin call that passes `null`
  where the API takes none (`config.get("k", null)`) no longer compiles. JSpecify is annotations only and is not
  needed at run time.
- A converter passed to `get(key, converter)` or `get(key, converter, default)` that returns `null` now fails with a
  `ConfigurationException` naming the key and its source, instead of returning `null` into a non-null API.
- YAML and JSON files: `classpath`, `resource`, `file` and `requiredFile` read `.yaml`, `.yml` and `.json` by
  name, with the same keys as properties (nested keys joined with `.`, lists of values comma-joined, lists of mappings
  indexed as `servers[0].host`). Opt in by adding `org.snakeyaml:snakeyaml-engine` (on the module path also
  `requires org.snakeyaml.engine`); without it nothing changes.
- `Builder.withEnvironment(Map)` and `Builder.withSystemProperties(Map)` read environment variables and system
  properties from a map instead of the process, so the overrides of a configuration can be tested.
- `getList` reads `\,` as a comma inside an item (the MicroProfile Config convention). A value that had a backslash
  right before a comma now reads differently.
- Robust against input from sources you don't control: references nested more than 32 deep, resolving to more than
  1 Mi characters, or adding more than 4 Mi in all, now fail `build()` naming the key and source, where 3.0.2 ran out
  of stack or memory.
- README: a Kotlin section.
- Release tags are now `v<version>` (this release: `v3.1.0`); earlier releases keep their tags.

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
