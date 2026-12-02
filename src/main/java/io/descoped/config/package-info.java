/**
 * Layered, immutable application configuration. Start with {@link io.descoped.config.DynamicConfiguration#builder()}.
 *
 * <p>No parameter, return value or type argument in this package is {@code null} unless it is annotated
 * {@link org.jspecify.annotations.Nullable} ({@link NullMarked}): Kotlin sees the types as non-null. A value that may
 * be missing is an {@link java.util.Optional}, as from {@link io.descoped.config.DynamicConfiguration#find(String)}.
 */
@NullMarked
package io.descoped.config;

import org.jspecify.annotations.NullMarked;
