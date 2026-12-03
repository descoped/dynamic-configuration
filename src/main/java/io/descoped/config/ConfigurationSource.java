package io.descoped.config;

import java.util.Map;

/**
 * A source of configuration values supplied by the application, for formats and systems the library does not read
 * itself (a vault, a remote store, a database). Add it with {@link DynamicConfiguration.Builder#source}.
 *
 * <p>{@link #load()} is called once when the configuration is built and again on every
 * {@link DynamicConfiguration#reload()}.
 */
public interface ConfigurationSource {

    /**
     * A short description of where the values come from, used for provenance and diagnostics, for example
     * {@code "vault secret/app"}.
     *
     * @return the source description; from Java, {@code null} names the source by its class
     */
    String name();

    /**
     * Reads the values of this source.
     *
     * @return the keys and values, in the order they should appear; from Java, a {@code null} map has no keys and
     *         an entry with a {@code null} key or value is not there
     */
    Map<String, String> load();

    /**
     * Whether every value of this source is a secret: masked in diagnostics, and taken literally ({@code ${..}} in
     * it is not resolved), since secret content such as a generated password is not configuration syntax.
     *
     * @return {@code true} if all values are secret; {@code false} by default
     */
    default boolean secret() {
        return false;
    }
}
