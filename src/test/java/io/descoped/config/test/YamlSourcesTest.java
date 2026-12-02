package io.descoped.config.test;

import io.descoped.config.ConfigurationException;
import io.descoped.config.DynamicConfiguration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class YamlSourcesTest {

    @TempDir
    Path dir;

    public record Db(String url, int pool) {
    }

    public record Server(String host, int port, Duration timeout, List<String> tags, Db db) {
    }

    @Test
    void nestedMappingsBecomeDottedKeysInDocumentOrder() throws IOException {
        Path file = write("app.yaml", """
                server:
                  port: 8080
                  host: localhost
                db:
                  url: jdbc:x
                alpha: 1
                """);
        DynamicConfiguration config = build(file);

        assertEquals(List.of("server.port", "server.host", "db.url", "alpha"), List.copyOf(config.asMap().keySet()));
        assertEquals(8080, config.getInt("server.port"));
        assertEquals("file " + file.toAbsolutePath().normalize(), config.sourceOf("db.url").orElseThrow());
    }

    @Test
    void valuesAreTheTextAsWritten() throws IOException {
        DynamicConfiguration config = build(write("app.yml", """
                hex: 0x1F
                exp: 1e3
                yes-no: yes
                octal: 08
                quoted: 'single'
                escaped: "tab\\there"
                block: |
                  line1
                  line2
                tagged: !!int 12
                """));

        assertEquals("0x1F", config.get("hex"));
        assertEquals("1e3", config.get("exp"));
        assertEquals("yes", config.get("yes-no"));
        assertThrows(ConfigurationException.class, () -> config.getBoolean("yes-no"), "true/false only, as properties");
        assertEquals("08", config.get("octal"));
        assertEquals("single", config.get("quoted"));
        assertEquals("tab\there", config.get("escaped"));
        assertEquals("line1\nline2\n", config.get("block"));
        assertEquals("12", config.get("tagged"));
    }

    @Test
    void plainNullIsEmptyAndStillDefinesTheKey() throws IOException {
        DynamicConfiguration config = DynamicConfiguration.builder()
                .file(write("app.yaml", "empty:\ntilde: ~\nword: null\nquoted: 'null'\n"))
                .withEnvironment(Map.of("MYAPP_TILDE", "from env"))
                .environment("MYAPP_")
                .profiles()
                .build();

        assertEquals("", config.get("empty"));
        assertEquals("from env", config.get("tilde"), "a null key is declared, so the environment overrides it");
        assertEquals("", config.get("word"));
        assertEquals("null", config.get("quoted"));
    }

    @Test
    void listsOfValuesAreCommaJoinedAndListsOfMappingsIndexed() throws IOException {
        DynamicConfiguration config = build(write("app.yaml", """
                tags: [a, b]
                block:
                  - x
                  - y
                commas: ['a,b', c]
                empty: []
                servers:
                  - host: one
                    port: 1
                  - host: two
                matrix:
                  - [a, b]
                  - c
                """));

        assertEquals(List.of("a", "b"), config.getList("tags"));
        assertEquals("a,b", config.get("tags"));
        assertEquals(List.of("x", "y"), config.getList("block"));
        assertEquals(List.of("a,b", "c"), config.getList("commas"));
        assertEquals(List.of(), config.getList("empty"));
        assertEquals("one", config.get("servers[0].host"));
        assertEquals("1", config.get("servers[0].port"));
        assertEquals("two", config.get("servers[1].host"));
        assertEquals(List.of("a", "b"), config.getList("matrix[0]"));
        assertEquals("c", config.get("matrix[1]"));
    }

    @Test
    void anchorsAndAliasesAreShared() throws IOException {
        DynamicConfiguration config = build(write("app.yaml", """
                defaults: &defaults
                  timeout: 5s
                  retries: 3
                service:
                  settings: *defaults
                name: &name svc
                copy: *name
                """));

        assertEquals("5s", config.get("service.settings.timeout"));
        assertEquals("3", config.get("service.settings.retries"));
        assertEquals("svc", config.get("copy"));
    }

    @Test
    void jsonIsReadByTheSameRules() throws IOException {
        DynamicConfiguration config = build(write("app.json", """
                {
                \t"server": {"port": 8080, "tls": true, "ratio": 0.5, "tags": ["a", "b"], "none": null},
                \t"text": "line\\nbreak \\u00e6"
                }
                """));

        assertEquals(8080, config.getInt("server.port"));
        assertTrue(config.getBoolean("server.tls"));
        assertEquals(0.5, config.getDouble("server.ratio"));
        assertEquals(List.of("a", "b"), config.getList("server.tags"));
        assertEquals("", config.get("server.none"));
        assertEquals("line\nbreak æ", config.get("text"));
    }

    @Test
    void bindReferencesProfilesAndOverridesWorkAsForProperties() throws IOException {
        Path file = write("application.yaml", """
                server:
                  host: localhost
                  port: 8080
                  timeout: 30s
                  tags: [a, b]
                  db:
                    url: jdbc:${server.host}
                    pool: 4
                """);
        write("application-dev.yaml", "server:\n  port: 9090\n");
        DynamicConfiguration config = DynamicConfiguration.builder()
                .file(file)
                .file(write("extra.properties", "server.timeout=5s\n"))
                .withEnvironment(Map.of("MYAPP_SERVER_DB_POOL", "8"))
                .environment("MYAPP_")
                .profiles("dev")
                .build();

        Server server = config.bind("server", Server.class);
        assertEquals(new Server("localhost", 9090, Duration.ofSeconds(5), List.of("a", "b"), new Db("jdbc:localhost", 8)),
                server);
    }

    @Test
    void classpathAndMissingFilesWorkAsForProperties() throws IOException {
        DynamicConfiguration config = DynamicConfiguration.builder()
                .classpath("application.yaml")
                .file(dir.resolve("missing.yaml"))
                .profiles()
                .build();

        assertEquals("from yaml", config.get("yaml.greeting"));
        assertTrue(config.sourceOf("yaml.greeting").orElseThrow().startsWith("classpath "));
        assertThrows(ConfigurationException.class,
                () -> DynamicConfiguration.builder().requiredFile(dir.resolve("missing.yaml")).build());
    }

    @Test
    void emptyDocumentsHaveNoKeys() throws IOException {
        assertTrue(build(write("empty.yaml", "")).asMap().isEmpty());
        assertTrue(build(write("comments.yaml", "# nothing\n")).asMap().isEmpty());
        assertTrue(build(write("empty.json", "{}")).asMap().isEmpty());
    }

    @Test
    void unsupportedStructuresFailNamingFileLineAndColumn() throws IOException {
        assertMalformed("dup.yaml", "a: 1\na: 2\n", "malformed YAML (line 2, column 1: key 'a' is defined twice)");
        assertMalformed("dup2.yaml", "a.b: 1\na:\n  b: 2\n", "line 3, column 3: key 'a.b' is defined twice");
        assertMalformed("multi.yaml", "a: 1\n---\nb: 2\n", "line 2, column 1: more than one document");
        assertMalformed("merge.yaml", "base: &b\n  x: 1\ncopy:\n  <<: *b\n", "merge keys (<<) are not supported");
        assertMalformed("list.yaml", "- a\n- b\n", "line 1, column 1: the document is not a mapping");
        assertMalformed("scalar.yaml", "just text\n", "the document is not a mapping");
        assertMalformed("key.yaml", "? [a, b]\n: 1\n", "a key must be a value, not a mapping or a list");
        assertMalformed("emptykey.yaml", "a:\n  '': 1\n", "a key is empty");
        assertMalformed("alias.yaml", "a: *nowhere\n", "alias *nowhere has no anchor before it");
        assertMalformed("syntax.yaml", "a: [unclosed\n", "malformed YAML (line 2, column 1: expected ',' or ']'");
        assertMalformed("dup.json", "{\"a\": 1, \"a\": 2}", "malformed JSON (line 1, column 10: key 'a' is defined twice)");
    }

    @Test
    void malformedUtf8Fails() throws IOException {
        Path file = dir.resolve("bad.yaml");
        Files.write(file, new byte[]{'a', ':', ' ', (byte) 0xC3, (byte) 0x28, '\n'});
        ConfigurationException e = assertThrows(ConfigurationException.class, () -> build(file));
        assertTrue(e.getMessage().endsWith(": not valid UTF-8"), e.getMessage());
    }

    @Test
    void parseErrorsNeverQuoteTheContent() throws IOException {
        String secret = "s3cr3t-Value-91";
        for (String content : List.of(
                "db:\n  password: " + secret + "\n bad: x\n",
                "password: " + secret + "\nbad: [unclosed, " + secret + "\n",
                "a: \"" + secret + "\n")) {
            ConfigurationException e = assertThrows(ConfigurationException.class,
                    () -> build(write("leak.yaml", content)));
            assertFalse(e.getMessage().contains(secret), e.getMessage());
            assertEquals(null, e.getCause(), "the parser's exception quotes the content");
        }
    }

    @Test
    void secretKeysFromYamlAreMasked() throws IOException {
        DynamicConfiguration config = build(write("app.yaml", "db:\n  password: hunter2-yaml\n  user: app\n"));
        assertFalse(config.describe().contains("hunter2-yaml"));
        assertTrue(config.describe().contains("db.user"));
    }

    private DynamicConfiguration build(Path file) {
        return DynamicConfiguration.builder().file(file).profiles().build();
    }

    private void assertMalformed(String name, String content, String expected) throws IOException {
        Path file = write(name, content);
        ConfigurationException e = assertThrows(ConfigurationException.class, () -> build(file));
        assertTrue(e.getMessage().startsWith("Cannot read file " + file.toAbsolutePath().normalize()), e.getMessage());
        assertTrue(e.getMessage().contains(expected), e.getMessage());
    }

    private Path write(String name, String content) throws IOException {
        return Files.writeString(dir.resolve(name), content, StandardCharsets.UTF_8);
    }
}
