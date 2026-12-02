/**
 * The tests, as a module of their own that uses the library the way an application does. Open, so that JUnit can
 * reach the test classes.
 */
open module io.descoped.dynamic.config.test {
    requires io.descoped.dynamic.config;
    requires org.junit.jupiter.api;
    // Optional for the library (requires static): required here, so that the YAML and JSON tests find it, in Maven and
    // in an IDE, which puts on the module path only what this module reaches.
    requires org.snakeyaml.engine;
    // The slf4j provider whose log SecretsTest reads; required for the same reason.
    requires org.slf4j.simple;
}
