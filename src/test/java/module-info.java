// The tests run inside the library's module: this descriptor replaces module-info.java for them, opens the module to
// JUnit and requires what only the tests need (JUnit, and SnakeYAML, which the library requires static).
open module io.descoped.dynamic.config {
    requires org.slf4j;
    requires static transitive org.jspecify;
    requires org.snakeyaml.engine;
    requires org.junit.jupiter.api;

    exports io.descoped.config;
}
