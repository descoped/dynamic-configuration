package io.descoped.config.internal;

import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.events.AliasEvent;
import org.snakeyaml.engine.v2.events.Event;
import org.snakeyaml.engine.v2.events.NodeEvent;
import org.snakeyaml.engine.v2.events.ScalarEvent;
import org.snakeyaml.engine.v2.exceptions.Mark;
import org.snakeyaml.engine.v2.exceptions.MarkedYamlEngineException;
import org.snakeyaml.engine.v2.exceptions.YamlEngineException;
import org.snakeyaml.engine.v2.parser.ParserImpl;
import org.snakeyaml.engine.v2.scanner.StreamReader;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Reads YAML, and JSON (which YAML 1.2 includes), into the flat keys a properties file gives: nested mappings join
 * their keys with {@code .}; a list of values is one key with the items joined by {@code ,} (a comma in an item
 * escaped as {@code \,}); a list holding mappings or lists gives indexed keys ({@code servers[0].host}). Values are
 * the text as written, and a plain null ({@code ~}, {@code null}, nothing) is the empty string.
 *
 * <p>Uses SnakeYAML Engine's event parser, never its composer: the composer recurses once per nesting level and
 * overflows the stack on deeply nested input. The events build a small tree here, aliases sharing the anchored node,
 * so reading is linear. Untrusted input cannot exhaust the stack or memory: nesting deeper than {@link #MAX_DEPTH} and
 * aliases that expand the keys and values beyond the parser's own input limit are malformed.
 *
 * <p>Only {@link Resolver} uses this class, and only after {@link YamlSupport} has found SnakeYAML Engine. A
 * malformed document fails with an {@link IllegalArgumentException} naming the line and column; its message never
 * quotes the content, and SnakeYAML's exception is never its cause, since both can quote a secret.
 */
final class YamlReader {

    /** Deepest nesting of mappings and lists; the same depth {@link Interpolator} allows for references. */
    static final int MAX_DEPTH = 32;

    /** SnakeYAML's default input limit, in code points: what a file may expand to through its aliases. */
    private static final int MAX_SIZE = LoadSettings.builder().build().getCodePointLimit();

    private static final Set<String> NULLS = Set.of("", "~", "null", "Null", "NULL");

    private YamlReader() {
    }

    private sealed interface Node {
        int line();

        int column();
    }

    private record Scalar(String text, boolean plain, int line, int column) implements Node {
    }

    private record Mapping(List<Scalar> keys, List<Node> values, int line, int column) implements Node {
    }

    private record Sequence(List<Node> items, int line, int column) implements Node {
    }

    /**
     * Reads one document. An empty document has no keys.
     *
     * @throws IOException              if reading fails, including malformed UTF-8
     * @throws IllegalArgumentException if the document is malformed or not a mapping
     */
    static Map<String, String> read(Reader reader, String label) throws IOException {
        Node root;
        try {
            root = parse(reader, label);
        } catch (YamlEngineException e) {
            if (e.getCause() instanceof IOException io) {
                throw io;
            }
            if (e.getCause() instanceof UncheckedIOException io) {
                throw io.getCause();
            }
            throw malformed(e);
        }
        Map<String, String> out = new LinkedHashMap<>();
        if (root == null || root instanceof Scalar scalar && scalar.text().isEmpty()) {
            return out;
        }
        if (!(root instanceof Mapping)) {
            throw malformed(root, "the document is not a mapping");
        }
        new Flattener(out).flatten("", root, root);
        return out;
    }

    private static Node parse(Reader reader, String label) {
        LoadSettings settings = LoadSettings.builder().setLabel(label).build();
        ParserImpl parser = new ParserImpl(settings, new StreamReader(settings, reader));
        Deque<Builder> open = new ArrayDeque<>();
        Map<String, Node> anchors = new HashMap<>();
        Node root = null;
        int documents = 0;
        while (parser.hasNext()) {
            Event event = parser.next();
            Node done = null;
            switch (event.getEventId()) {
                case DocumentStart -> {
                    if (++documents > 1) {
                        throw malformed(event, "more than one document");
                    }
                }
                case MappingStart, SequenceStart -> {
                    if (open.size() >= MAX_DEPTH) {
                        throw malformed(event, "nested more than " + MAX_DEPTH + " deep");
                    }
                    open.push(new Builder(event));
                }
                case MappingEnd, SequenceEnd -> {
                    Builder closed = open.pop();
                    done = register(closed.build(), closed.start(), anchors);
                }
                case Scalar -> {
                    ScalarEvent scalar = (ScalarEvent) event;
                    boolean plain = scalar.isPlain();
                    String text = plain && NULLS.contains(scalar.getValue()) ? "" : scalar.getValue();
                    done = register(new Scalar(text, plain, line(event), column(event)), scalar, anchors);
                }
                case Alias -> {
                    String name = ((AliasEvent) event).getAlias().getValue();
                    done = anchors.get(name);
                    if (done == null) {
                        throw malformed(event, "alias *" + name + " has no anchor before it");
                    }
                }
                default -> {
                    // stream start and end, document end, comments
                }
            }
            if (done != null) {
                if (open.isEmpty()) {
                    root = done;
                } else {
                    open.peek().add(done, event);
                }
            }
        }
        return root;
    }

    private static Node register(Node node, NodeEvent event, Map<String, Node> anchors) {
        if (event != null) {
            event.getAnchor().ifPresent(anchor -> anchors.put(anchor.getValue(), node));
        }
        return node;
    }

    /** A mapping or list being read: its start event, and its entries so far. */
    private static final class Builder {
        private final NodeEvent start;
        private final boolean mapping;
        private final List<Scalar> keys = new ArrayList<>();
        private final List<Node> values = new ArrayList<>();
        private Scalar pendingKey;

        Builder(Event start) {
            this.start = (NodeEvent) start;
            this.mapping = start.getEventId() == Event.ID.MappingStart;
        }

        void add(Node node, Event at) {
            if (!mapping) {
                values.add(node);
            } else if (pendingKey != null) {
                keys.add(pendingKey);
                values.add(node);
                pendingKey = null;
            } else if (node instanceof Scalar key) {
                if (key.plain() && key.text().equals("<<")) {
                    throw malformed(at, "merge keys (<<) are not supported");
                }
                if (key.text().isEmpty()) {
                    throw malformed(at, "a key is empty");
                }
                pendingKey = key;
            } else {
                throw malformed(at, "a key must be a value, not a mapping or a list");
            }
        }

        Node build() {
            Node node = mapping
                    ? new Mapping(List.copyOf(keys), List.copyOf(values), line(start), column(start))
                    : new Sequence(List.copyOf(values), line(start), column(start));
            return node;
        }

        NodeEvent start() {
            return start;
        }
    }

    /**
     * Writes the tree as flat keys, in document order. Aliases can make the tree deeper and larger than the text, so
     * the depth is counted again here, after aliases, and every node visited is charged against the size limit, not
     * only those that give a key: aliases to empty mappings would otherwise cost time without counting.
     */
    private static final class Flattener {
        private final Map<String, String> out;
        private long size;

        Flattener(Map<String, String> out) {
            this.out = out;
        }

        /** {@code at} is where the key was written, for messages: an alias's node sits at its anchor. */
        void flatten(String key, Node node, Node at) {
            flatten(key, node, at, 0);
        }

        private void flatten(String key, Node node, Node at, int depth) {
            if (depth > MAX_DEPTH) {
                throw malformed(at, "its aliases nest it more than " + MAX_DEPTH + " deep");
            }
            charge(key.length() + 1L, at);
            if (node instanceof Mapping mapping) {
                for (int i = 0; i < mapping.keys().size(); i++) {
                    Scalar name = mapping.keys().get(i);
                    flatten(key.isEmpty() ? name.text() : key + "." + name.text(), mapping.values().get(i), name,
                            depth + 1);
                }
            } else if (node instanceof Sequence sequence) {
                if (sequence.items().stream().allMatch(Scalar.class::isInstance)) {
                    List<String> items = new ArrayList<>();
                    for (Node item : sequence.items()) {
                        items.add(((Scalar) item).text().replace(",", "\\,"));
                    }
                    put(key, String.join(",", items), at);
                } else {
                    for (int i = 0; i < sequence.items().size(); i++) {
                        flatten(key + "[" + i + "]", sequence.items().get(i), at, depth + 1);
                    }
                }
            } else {
                put(key, ((Scalar) node).text(), at);
            }
        }

        private void put(String key, String value, Node at) {
            charge(value.length(), at);
            if (out.putIfAbsent(key, value) != null) {
                throw malformed(at, "key '" + key + "' is defined twice");
            }
        }

        private void charge(long characters, Node at) {
            size += characters;
            if (size > MAX_SIZE) {
                throw malformed(at, "its aliases expand it beyond " + MAX_SIZE + " characters");
            }
        }
    }

    private static int line(Event event) {
        return event.getStartMark().map(mark -> mark.getLine() + 1).orElse(0);
    }

    private static int column(Event event) {
        return event.getStartMark().map(mark -> mark.getColumn() + 1).orElse(0);
    }

    private static IllegalArgumentException malformed(Event at, String what) {
        return new IllegalArgumentException(position(line(at), column(at)) + what);
    }

    private static IllegalArgumentException malformed(Node at, String what) {
        return new IllegalArgumentException(position(at.line(), at.column()) + what);
    }

    /** SnakeYAML's problem names at most one character or a token kind; its full message quotes the lines. */
    private static IllegalArgumentException malformed(YamlEngineException e) {
        if (e instanceof MarkedYamlEngineException marked) {
            Optional<Mark> mark = marked.getProblemMark();
            return new IllegalArgumentException(position(mark.map(m -> m.getLine() + 1).orElse(0),
                    mark.map(m -> m.getColumn() + 1).orElse(0)) + marked.getProblem());
        }
        // Without a mark: the input limit, or a character YAML does not allow; neither message quotes content.
        String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage().lines().findFirst()
                .orElse(e.getClass().getSimpleName());
        return new IllegalArgumentException(message);
    }

    private static String position(int line, int column) {
        return line == 0 ? "" : "line " + line + ", column " + column + ": ";
    }
}
