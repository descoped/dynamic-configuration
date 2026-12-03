package io.descoped.config.test;

import io.descoped.config.DynamicConfiguration;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.net.URI;
import java.net.URL;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The API is null-marked: every reference parameter that is not {@code @Nullable} rejects {@code null} at once, so a
 * Java caller learns what a Kotlin caller's compiler already says.
 */
class NullArgumentsTest {

    @Test
    void configurationRejectsNullArguments() throws Exception {
        DynamicConfiguration config = DynamicConfiguration.builder().value("k", "PT1S").build();
        assertEquals(List.of(), accepted(DynamicConfiguration.class, () -> config));
    }

    @Test
    void builderRejectsNullArguments() throws Exception {
        assertEquals(List.of(), accepted(DynamicConfiguration.Builder.class, DynamicConfiguration::builder));
    }

    @Test
    void resourceIsTheOnlyNullableParameter() throws Exception {
        DynamicConfiguration.builder().resource(null).build();
        assertEquals(URL.class, DynamicConfiguration.Builder.class.getMethod("resource", URL.class).getParameterTypes()[0]);
    }

    /** The methods that accepted a null argument, as {@code name(parameter index)}. */
    private static List<String> accepted(Class<?> type, java.util.function.Supplier<Object> target) throws Exception {
        List<String> accepted = new ArrayList<>();
        for (Method method : type.getMethods()) {
            if (Modifier.isStatic(method.getModifiers()) || method.getDeclaringClass() == Object.class
                    || method.getName().equals("equals")) {
                continue;
            }
            Parameter[] parameters = method.getParameters();
            for (int i = 0; i < parameters.length; i++) {
                Class<?> p = parameters[i].getType();
                if (p.isPrimitive() || (method.getName().equals("resource") && p == URL.class)) {
                    continue;
                }
                Object[] args = arguments(method);
                args[i] = null;
                try {
                    method.invoke(target.get(), args);
                    accepted.add(method.getName() + "(" + i + ")");
                } catch (InvocationTargetException e) {
                    if (!(e.getCause() instanceof NullPointerException)) {
                        accepted.add(method.getName() + "(" + i + "): " + e.getCause());
                    }
                }
            }
        }
        accepted.sort(null);
        return accepted;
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
            return NullArgumentsTest.class.getResource("/application.properties");
        }
        if (type == Object.class) {
            return "default";
        }
        if (type == URI.class) {
            return URI.create("x:y");
        }
        if (type.getSimpleName().equals("ConfigurationSource")) {
            return new io.descoped.config.ConfigurationSource() {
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
