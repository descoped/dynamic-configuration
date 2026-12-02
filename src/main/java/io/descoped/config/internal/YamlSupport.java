package io.descoped.config.internal;

/**
 * Whether SnakeYAML Engine, the optional parser for YAML and JSON files, can be used. The library declares it
 * {@code requires static}: on the module path it is resolved only when the application requires it (or names it with
 * {@code --add-modules}), and a named module cannot use it from the class path. This is checked before
 * {@link YamlReader} is touched, so without the parser no SnakeYAML class is ever loaded.
 */
final class YamlSupport {

    private static final String MODULE = "org.snakeyaml.engine";

    /** What to add, for an error message; {@code null} when the parser can be used. Checked once. */
    private static final String MISSING = check();

    private YamlSupport() {
    }

    /** {@code null} when the parser can be used, otherwise what the application has to add. */
    static String missing() {
        return MISSING;
    }

    private static String check() {
        Module self = YamlSupport.class.getModule();
        boolean available;
        if (self.isNamed()) {
            ModuleLayer layer = self.getLayer();
            available = layer != null && layer.findModule(MODULE).filter(self::canRead).isPresent();
        } else {
            try {
                Class.forName("org.snakeyaml.engine.v2.api.LoadSettings", false, YamlSupport.class.getClassLoader());
                available = true;
            } catch (ClassNotFoundException e) {
                available = false;
            }
        }
        return available ? null : "reading YAML and JSON needs org.snakeyaml:snakeyaml-engine: add the dependency, and"
                + " on the module path also `requires " + MODULE + ";` in the application's module-info";
    }
}
