package io.descoped.config.internal;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Resolves {@code ${key}} and {@code ${key:default}} references between values. {@code $${} is a literal
 * {@code ${}. Defaults may contain references. A value that uses a secret becomes secret. Literal values (from secret
 * sources) are taken as they are. Missing references without a default and cycles are collected and reported
 * together, each naming the key and its source.
 *
 * <p>Configuration may come from untrusted sources, so more problems are reported the same way instead of exhausting
 * the stack or memory: references nested more than {@link #MAX_DEPTH} deep, counting a chain of keys
 * ({@code a=${b}}, {@code b=${c}}, ...) and defaults inside defaults alike; a value that would resolve to more than
 * {@link #MAX_LENGTH} characters ({@code a=${b}${b}}, {@code b=${c}${c}}, ... doubles at every step); and references
 * that together expand the configuration by more than {@link #MAX_TOTAL} characters (many keys copying one large
 * value).
 */
final class Interpolator {

    /** Deepest nesting of references; the same depth {@link YamlReader} allows for YAML. */
    static final int MAX_DEPTH = 32;

    /** Longest resolved value, in characters: 1 Mi. */
    static final int MAX_LENGTH = 1 << 20;

    /** Most characters all references together may add to the configuration: 4 Mi. */
    static final long MAX_TOTAL = 1L << 22;

    private final Map<String, Value> raw;
    private final Map<String, Value> resolved = new HashMap<>();
    private final Set<String> errors = new LinkedHashSet<>();
    /** Characters written by expansions so far, against {@link #MAX_TOTAL}. */
    private long expanded;

    private Interpolator(Map<String, Value> raw) {
        this.raw = raw;
    }

    /** Returns the resolved values in the same order, plus every problem found. */
    static Result resolve(Map<String, Value> raw) {
        Interpolator interpolator = new Interpolator(raw);
        Map<String, Value> out = new LinkedHashMap<>();
        for (String key : raw.keySet()) {
            out.put(key, interpolator.resolveKey(key, new ArrayDeque<>()));
        }
        return new Result(out, List.copyOf(interpolator.errors));
    }

    record Result(Map<String, Value> values, List<String> errors) {
    }

    private Value resolveKey(String key, Deque<String> chain) {
        Value done = resolved.get(key);
        if (done != null) {
            return done;
        }
        Value value = raw.get(key);
        if (chain.contains(key)) {
            List<String> cycle = new ArrayList<>(chain);
            cycle.subList(0, cycle.indexOf(key)).clear();
            List<String> sources = new ArrayList<>();
            for (String member : cycle) {
                sources.add(member + " from " + raw.get(member).source());
            }
            cycle.add(key);
            errors.add("reference cycle " + String.join(" -> ", cycle) + " (" + String.join(", ", sources) + ")");
            return value;
        }
        if (value.literal() || value.text().indexOf('$') < 0) {
            resolved.put(key, value);
            return value;
        }
        chain.addLast(key);
        Value result;
        try {
            Expansion expansion = expand(value.text(), key, chain, 0);
            result = new Value(expansion.text, value.source(), value.secret() || expansion.secret);
        } catch (TooLong e) {
            errors.add(describe(key) + (e.total
                    ? " makes references expand the configuration by more than " + MAX_TOTAL + " characters"
                    : " resolves to more than " + MAX_LENGTH + " characters"));
            result = value;
        } finally {
            chain.removeLast();
        }
        resolved.put(key, result);
        return result;
    }

    private record Expansion(String text, boolean secret) {
    }

    /** The text being built, and whether any secret went into it. */
    private final class Output {
        private final StringBuilder text;
        private boolean secret;

        Output(int capacity) {
            this.text = new StringBuilder(capacity);
        }

        void append(String part, boolean fromSecret) {
            append(part);
            secret |= fromSecret;
        }

        void append(CharSequence part) {
            append(part, 0, part.length());
        }

        void append(CharSequence part, int start, int end) {
            grow(end - start);
            text.append(part, start, end);
        }

        void append(char c) {
            grow(1);
            text.append(c);
        }

        private void grow(int characters) {
            if (text.length() + characters > MAX_LENGTH) {
                throw TooLong.VALUE;
            }
            expanded += characters;
            if (expanded > MAX_TOTAL) {
                throw TooLong.TOTAL;
            }
        }

        Expansion toExpansion() {
            return new Expansion(text.toString(), secret);
        }
    }

    /**
     * A value grew beyond {@link #MAX_LENGTH}, or all expansions beyond {@link #MAX_TOTAL}; caught where the key's
     * resolution started. No stack trace.
     */
    private static final class TooLong extends RuntimeException {
        private static final long serialVersionUID = 1L;
        static final TooLong VALUE = new TooLong(false);
        static final TooLong TOTAL = new TooLong(true);

        final boolean total;

        private TooLong(boolean total) {
            super(null, null, false, false);
            this.total = total;
        }
    }

    /** {@code nesting} counts the defaults this text sits in; with the chain of keys it makes the depth. */
    private Expansion expand(String text, String owner, Deque<String> chain, int nesting) {
        Output out = new Output(text.length());
        int i = 0;
        while (i < text.length()) {
            if (text.startsWith("$${", i)) {
                out.append("${");
                i += 3;
            } else if (text.startsWith("${", i)) {
                i = appendReference(text, i, owner, chain, nesting, out);
            } else {
                out.append(text.charAt(i));
                i++;
            }
        }
        return out.toExpansion();
    }

    /**
     * Appends the value of the reference starting at {@code start} (at {@code ${}) and returns the index after it. A
     * problem is recorded and the reference kept as written when it is unterminated (the rest of the text is taken) or
     * names a missing key without a default.
     */
    private int appendReference(String text, int start, String owner, Deque<String> chain, int nesting, Output out) {
        int end = closingBrace(text, start + 2);
        if (end < 0) {
            errors.add(describe(owner) + " has an unterminated reference");
            out.append(text, start, text.length());
            return text.length();
        }
        if (chain.size() + nesting >= MAX_DEPTH) {
            errors.add(describe(chain.peekFirst()) + " has references nested more than " + MAX_DEPTH + " deep");
            out.append(text, start, end + 1);
            return end + 1;
        }
        String expression = text.substring(start + 2, end);
        int colon = topLevelColon(expression);
        String name = colon < 0 ? expression : expression.substring(0, colon);
        if (raw.containsKey(name)) {
            Value referenced = resolveKey(name, chain);
            out.append(referenced.text(), referenced.secret());
        } else if (colon >= 0) {
            Expansion fallback = expand(expression.substring(colon + 1), owner, chain, nesting + 1);
            out.append(fallback.text, fallback.secret);
        } else {
            errors.add(describe(owner) + " references missing key '" + name + "'");
            out.append(text, start, end + 1);
        }
        return end + 1;
    }

    private String describe(String key) {
        return "'" + key + "' from " + raw.get(key).source();
    }

    /** Index of the {@code }} closing a reference whose body starts at {@code from}, or -1. */
    private static int closingBrace(String text, int from) {
        int depth = 0;
        int i = from;
        while (i < text.length()) {
            if (text.startsWith("${", i)) {
                depth++;
                i += 2;
                continue;
            }
            if (text.charAt(i) == '}') {
                if (depth == 0) {
                    return i;
                }
                depth--;
            }
            i++;
        }
        return -1;
    }

    /** Index of the first {@code :} outside nested references, or -1. */
    private static int topLevelColon(String expression) {
        int depth = 0;
        int i = 0;
        while (i < expression.length()) {
            if (expression.startsWith("${", i)) {
                depth++;
                i += 2;
                continue;
            }
            char c = expression.charAt(i);
            if (c == '}') {
                depth--;
            } else if (c == ':' && depth == 0) {
                return i;
            }
            i++;
        }
        return -1;
    }
}
