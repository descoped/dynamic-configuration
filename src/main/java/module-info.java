/**
 * Layered, immutable application configuration.
 *
 * <p>A configuration is declared with {@link io.descoped.config.DynamicConfiguration#builder()} as an ordered list of
 * sources, where a source added later wins over one added earlier:
 *
 * <ul>
 *     <li>properties, YAML or JSON from the class path, from a URL the application located itself, or from a file
 *     (YAML and JSON need the optional {@code org.snakeyaml.engine});</li>
 *     <li>a directory of secret files, one file per key (Kubernetes and Docker secrets);</li>
 *     <li>environment variables and system properties, which only <em>override</em> keys other sources define;
 *     environment names follow the MicroProfile Config mapping ({@code a.b-c} is read from {@code A_B_C});</li>
 *     <li>programmatic values and application-supplied {@link io.descoped.config.ConfigurationSource}s.</li>
 * </ul>
 *
 * <p>Profiles add {@code name-<profile>.<extension>} siblings, values may reference other keys with
 * {@code ${key}} or {@code ${key:default}}, and the result is an immutable snapshot with typed getters, record
 * binding, provenance and masking of secrets.
 */
// The tests use src/test/java/module-info.java in its place: keep its requires and exports in step with this one.
module io.descoped.dynamic.config {
    requires org.slf4j;
    // The nullness annotations: read by compilers (transitive, so modules that use this one see them), not needed
    // at run time (static).
    requires static transitive org.jspecify;
    // Reads YAML and JSON files when the application adds it (and requires it on the module path); optional.
    requires static org.snakeyaml.engine;

    exports io.descoped.config;
}
