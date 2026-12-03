package io.descoped.config.test;

import io.descoped.config.ConfigurationException;
import io.descoped.config.ConfigurationSource;
import io.descoped.config.DynamicConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.net.URI;
import java.net.URL;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Java first: {@code null} means "not there", and no public method throws {@link NullPointerException}. Kotlin sees
 * the declared (null-marked) types and cannot pass {@code null} where they say non-null.
 */
class NullMeansNotThereTest {

    private final DynamicConfiguration config = DynamicConfiguration.builder()
            .value("name", "app").value("timeout", "PT1S").value("mode", "on").value("hosts", "a,b").build();

    @Test
    void noConfigurationMethodThrowsNullPointerException() throws Exception {
        assertEquals(List.of(), nullPointers(DynamicConfiguration.class, () -> config, false));
    }

    @Test
    void noBuilderMethodThrowsNullPointerException() throws Exception {
        assertEquals(List.of(), nullPointers(DynamicConfiguration.Builder.class, DynamicConfiguration::builder, true));
    }

    @Test
    void aNullKeyIsAKeyNoSourceDefines() {
        assertEquals(Optional.empty(), config.find(null));
        assertEquals(Optional.empty(), config.sourceOf(null));
        assertEquals("fallback", config.get(null, "fallback"));
        assertEquals(7, config.getInt(null, 7));
        ConfigurationException e = assertThrows(ConfigurationException.class, () -> config.get(null));
        assertTrue(e.getMessage().startsWith("Missing configuration key 'null'"), e.getMessage());
    }

    @Test
    void aNullDefaultIsReturnedAsItIs() {
        assertNull(config.get("missing", (String) null));
        assertNull(config.getList("missing", null));
        assertNull(config.getDuration("missing", null));
        assertNull(config.getEnum("missing", Mode.class, null));
        assertNull(config.get("missing", URI::create, null));
        assertEquals("app", config.get("name", (String) null));
    }

    @Test
    void aConverterThatReturnsNullForAValueThatIsThereIsAnError() {
        // A lookup converter returns null for a mistyped value: a default must not hide the typo.
        Function<String, Mode> lookup = text -> Map.of("on", Mode.ON).get(text);
        DynamicConfiguration typo = DynamicConfiguration.builder().value("mode", "onn").build();
        List<Executable> reads = List.of(() -> typo.get("mode", lookup), () -> typo.get("mode", lookup, Mode.ON));
        for (Executable read : reads) {
            ConfigurationException e = assertThrows(ConfigurationException.class, read);
            assertTrue(e.getMessage().contains("'mode' from values is not a valid value: the converter returned null"),
                    e.getMessage());
        }
        assertEquals(Mode.ON, typo.get("missing", lookup, Mode.ON));
    }

    @Test
    void whatCannotBeNotThereIsAConfigurationError() {
        assertTrue(assertThrows(ConfigurationException.class, () -> config.get("name", (Function<String, ?>) null))
                .getMessage().contains("no converter given"));
        assertTrue(assertThrows(ConfigurationException.class, () -> config.getEnum("mode", null))
                .getMessage().contains("no enum type given"));
        assertTrue(assertThrows(ConfigurationException.class, () -> config.bind("", null))
                .getMessage().contains("no record class given"));
        assertThrows(ConfigurationException.class, () -> DynamicConfiguration.builder().requiredFile(null));
        assertThrows(IllegalArgumentException.class, () -> DynamicConfiguration.builder().strictEnvironment(null));
    }

    @Test
    void aNullPrefixHasNoKeysUnderIt() {
        assertEquals(Map.of(), config.subset(null).asMap());
        assertEquals(Map.of(), config.subset(null).reload().asMap());
        ConfigurationException e = assertThrows(ConfigurationException.class, () -> config.bind(null, Sample.class));
        assertTrue(e.getMessage().contains("missing key 'k'"), e.getMessage());
    }

    @Test
    void aNullGivenToTheBuilderAddsNothing() {
        Map<String, String> withNulls = new LinkedHashMap<>();
        withNulls.put("kept", "yes");
        withNulls.put("no.value", null);
        withNulls.put(null, "no key");
        DynamicConfiguration built = DynamicConfiguration.builder()
                .value("a", "1").value("a", null).value(null, "2")
                .values(withNulls).values(null)
                .file(null).directory(null).classpath(null).resource(null).source(null)
                .secret((String[]) null).secret("a", null)
                .build();
        assertEquals(Map.of("a", "1", "kept", "yes"), built.asMap());
        assertEquals("****", built.describe().lines().filter(line -> line.startsWith("a = "))
                .findFirst().orElseThrow().substring(4, 8));
    }

    @Test
    void nullPrefixesAreNoPrefix() {
        DynamicConfiguration built = DynamicConfiguration.builder().value("server.port", "8080")
                .environment(null).systemProperties(null)
                .withEnvironment(Map.of("SERVER_PORT", "9090"))
                .withSystemProperties(Map.of())
                .build();
        assertEquals("9090", built.get("server.port"));
    }

    @Test
    void nullEntriesInTheTestEnvironmentAreNotThere() {
        Map<String, String> withNulls = new LinkedHashMap<>();
        withNulls.put("SERVER_PORT", null);
        withNulls.put(null, "x");
        DynamicConfiguration built = DynamicConfiguration.builder().value("server.port", "8080").environment()
                .withEnvironment(withNulls).withSystemProperties(null).build();
        assertEquals("8080", built.get("server.port"));
        DynamicConfiguration.builder().withEnvironment(null).build();
    }

    @Test
    void aNullProfileIsNotThere() {
        DynamicConfiguration built = DynamicConfiguration.builder().profiles("test", null)
                .withEnvironment(Map.of()).withSystemProperties(Map.of()).build();
        assertEquals(List.of("test"), built.activeProfiles());
        DynamicConfiguration notCalled = DynamicConfiguration.builder().profiles((String[]) null)
                .withEnvironment(Map.of("CONFIG_PROFILES", "dev")).withSystemProperties(Map.of()).build();
        assertEquals(List.of("dev"), notCalled.activeProfiles());
    }

    @Test
    void aSourcesNullsAreNotThere() {
        Map<String, String> withNulls = new LinkedHashMap<>();
        withNulls.put("kept", "yes");
        withNulls.put("no.value", null);
        withNulls.put(null, "no key");
        DynamicConfiguration built = DynamicConfiguration.builder()
                .source(source("vault", withNulls)).source(source("empty", null)).source(source(null, Map.of("n", "1")))
                .build();
        assertEquals(Map.of("kept", "yes", "n", "1"), built.asMap());
        assertEquals("vault", built.sourceOf("kept").orElseThrow());
        assertTrue(built.sourceOf("n").orElseThrow().startsWith(NullMeansNotThereTest.class.getName()),
                built.sourceOf("n").orElseThrow());
    }

    @Test
    void anUnnamedSecretSourceIsMaskedUnderItsClassName() {
        ConfigurationSource unnamed = new ConfigurationSource() {
            @Override
            public String name() {
                return null;
            }

            @Override
            public Map<String, String> load() {
                return Map.of("db.password", "hunter2");
            }

            @Override
            public boolean secret() {
                return true;
            }
        };
        DynamicConfiguration built = DynamicConfiguration.builder().source(unnamed).build();
        String description = built.describe();
        assertTrue(description.contains("db.password = ****  [" + unnamed.getClass().getName() + "]"), description);
        assertTrue(!description.contains("hunter2"), description);
    }

    /**
     * Calls every public method with {@code null} in each reference parameter, the others filled in, and returns those
     * that threw {@link NullPointerException}, as {@code name(parameter index)}. A builder is also built.
     */
    private static List<String> nullPointers(Class<?> type, Supplier<Object> target, boolean build) throws Exception {
        List<String> thrown = new ArrayList<>();
        for (Method method : type.getMethods()) {
            if (Modifier.isStatic(method.getModifiers()) || method.getDeclaringClass() == Object.class
                    || method.getName().equals("build")) {
                continue;
            }
            Parameter[] parameters = method.getParameters();
            for (int i = 0; i < parameters.length; i++) {
                if (parameters[i].getType().isPrimitive()) {
                    continue;
                }
                Object[] args = arguments(method);
                args[i] = null;
                Object receiver = target.get();
                try {
                    method.invoke(receiver, args);
                    if (build) {
                        ((DynamicConfiguration.Builder) receiver).build();
                    }
                } catch (InvocationTargetException e) {
                    if (e.getCause() instanceof NullPointerException) {
                        thrown.add(method.getName() + "(" + i + "): " + e.getCause());
                    }
                } catch (NullPointerException e) {
                    thrown.add(method.getName() + "(" + i + ") at build: " + e);
                } catch (ConfigurationException | IllegalArgumentException e) {
                    // Configuration errors are fine here; only NullPointerException is not.
                }
            }
        }
        thrown.sort(null);
        return thrown;
    }

    static ConfigurationSource source(String name, Map<String, String> values) {
        return new ConfigurationSource() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public Map<String, String> load() {
                return values;
            }
        };
    }

    private static Object[] arguments(Method method) {
        Class<?>[] types = method.getParameterTypes();
        Object[] args = new Object[types.length];
        for (int i = 0; i < types.length; i++) {
            args[i] = sample(types[i], method);
        }
        return args;
    }

    private static Object sample(Class<?> type, Method method) {
        if (type == String.class) {
            return method.getName().contains("nvironment") ? "APP_" : "k";
        }
        if (type == String[].class) {
            return new String[]{"k"};
        }
        if (type == int.class) {
            return 1;
        }
        if (type == long.class) {
            return 1L;
        }
        if (type == double.class) {
            return 1.0;
        }
        if (type == boolean.class) {
            return true;
        }
        if (type == Duration.class) {
            return Duration.ZERO;
        }
        if (type == Class.class) {
            return method.getName().equals("bind") ? Sample.class : Mode.class;
        }
        if (type == Enum.class) {
            return Mode.ON;
        }
        if (type == Function.class) {
            return Function.identity();
        }
        if (type == List.class) {
            return List.of();
        }
        if (type == Map.class) {
            return Map.of();
        }
        if (type == Path.class) {
            return Path.of("does-not-exist.properties");
        }
        if (type == URL.class) {
            return NullMeansNotThereTest.class.getResource("/application.properties");
        }
        if (type == Object.class) {
            return "default";
        }
        if (type == URI.class) {
            return URI.create("x:y");
        }
        if (type == ConfigurationSource.class) {
            return new ConfigurationSource() {
                @Override
                public String name() {
                    return "test";
                }

                @Override
                public Map<String, String> load() {
                    return Map.of();
                }
            };
        }
        throw new IllegalStateException("no sample for " + type + " in " + method);
    }

    public enum Mode { ON }

    public record Sample(String k) {
    }
}
