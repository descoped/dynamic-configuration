#!/usr/bin/env bash
# JPMS consumer smoke test: compiles a small named module against the built library jar and runs it on the module
# path and on the class path, compiled for each (-Xlint:all -Werror). Run after `./mvnw package`. JSpecify (the
# nullness annotations, an optional dependency) is on no path of the consumer's, neither to compile nor to run; only
# jdeps, which checks the library itself, gets it. SnakeYAML Engine is optional: each path runs once without it (properties work, YAML fails
# naming the dependency) and once with it (on the module path resolved with --add-modules, as an application's
# `requires org.snakeyaml.engine` would).
set -euo pipefail

root=$(cd "$(dirname "$0")/../../.." && pwd)
it="$root/src/it/consumer"
out="$root/target/it-consumer"
cd "$root"

version=$(sed -n 's/^version=//p' target/maven-archiver/pom.properties)
jar="target/dynamic-configuration-$version.jar"
./mvnw -q -B -ntp dependency:build-classpath -DincludeScope=compile -Dmdep.outputFile=target/it-compile-path.txt
compile=$(cat target/it-compile-path.txt)
consumer=$(tr ':' '\n' < target/it-compile-path.txt | grep -v -e jspecify -e snakeyaml-engine | paste -sd: -)
case ":$compile:" in *jspecify*) ;; *) echo "expected JSpecify on the library's compile path (for jdeps)" >&2; exit 1 ;; esac
./mvnw -q -B -ntp dependency:build-classpath -DincludeScope=runtime -DexcludeArtifactIds=jspecify,snakeyaml-engine \
    -Dmdep.outputFile=target/it-runtime-path.txt
deps=$(cat target/it-runtime-path.txt)
case ":$deps:" in *jspecify*|*snakeyaml*) echo "JSpecify and SnakeYAML must not be on the base run path" >&2; exit 1 ;; esac
yaml=$(tr ':' '\n' < target/it-compile-path.txt | grep snakeyaml-engine)

rm -rf "$out"
mkdir -p "$out/classes" "$out/classpath"
javac --release 17 -Xlint:all -Werror --module-path "$jar:$consumer" -d "$out/classes" $(find "$it/src" -name '*.java')
javac --release 17 -Xlint:all -Werror --class-path "$jar:$consumer" -d "$out/classpath" \
    $(find "$it/src" -name '*.java' ! -name module-info.java)
cp -R "$it/resources/." "$out/classes/"
cp -R "$it/resources/." "$out/classpath/"

echo "== library module descriptor"
jar --describe-module --file "$jar"

echo "== jdeps: requires that are missing or unused"
jdeps --multi-release 17 --module-path "$jar:$compile" --check io.descoped.dynamic.config

echo "== module path"
java --module-path "$jar:$deps:$out/classes" --module consumer/consumer.Main module no-yaml
java --module-path "$jar:$deps:$yaml:$out/classes" --add-modules org.snakeyaml.engine \
    --module consumer/consumer.Main module yaml

echo "== class path"
java --class-path "$jar:$deps:$out/classpath" consumer.Main classpath no-yaml
java --class-path "$jar:$deps:$yaml:$out/classpath" consumer.Main classpath yaml
