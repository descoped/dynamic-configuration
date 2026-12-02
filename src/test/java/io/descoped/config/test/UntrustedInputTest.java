package io.descoped.config.test;

import io.descoped.config.ConfigurationException;
import io.descoped.config.DynamicConfiguration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Configuration may come from sources the application does not control. No input may exhaust the stack or memory:
 * each case fails {@code build()} with a problem naming the key and its source, as every other configuration problem
 * does.
 */
class UntrustedInputTest {

    @TempDir
    Path dir;

    @Test
    void referencesThatDoubleFailInsteadOfExhaustingMemory() {
        Map<String, String> values = new LinkedHashMap<>();
        for (int i = 0; i < 31; i++) {
            values.put("k" + i, "${k" + (i + 1) + "}${k" + (i + 1) + "}");
        }
        values.put("k31", "x");   // 2^31 characters if expanded

        ConfigurationException e = assertThrows(ConfigurationException.class,
                () -> DynamicConfiguration.builder().values(values).build());
        assertTrue(e.getMessage().startsWith("Invalid configuration references: "), e.getMessage());
        assertTrue(e.getMessage().contains("from values resolves to more than 1048576 characters"), e.getMessage());
    }

    @Test
    void manyKeysCopyingALargeValueFailInsteadOfExhaustingMemory() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("big", "x".repeat(900_000));
        for (int i = 0; i < 1_000; i++) {
            values.put("k" + i, "${big}");
        }
        ConfigurationException e = assertThrows(ConfigurationException.class,
                () -> DynamicConfiguration.builder().values(values).build());
        assertTrue(e.getMessage().contains("from values makes references expand the configuration by more than 4194304 characters"),
                e.getMessage().substring(0, 300));
    }

    @Test
    void aLongChainOfReferencesFailsInsteadOfOverflowingTheStack() {
        Map<String, String> values = new LinkedHashMap<>();
        for (int i = 0; i < 50_000; i++) {
            values.put("k" + i, "${k" + (i + 1) + "}");
        }
        values.put("k50000", "end");

        ConfigurationException e = assertThrows(ConfigurationException.class,
                () -> DynamicConfiguration.builder().values(values).build());
        assertTrue(e.getMessage().contains("'k0' from values has references nested more than 32 deep"), e.getMessage());
    }

    @Test
    void deeplyNestedDefaultsFailInsteadOfExhaustingMemory() {
        String value = "${a:".repeat(50_000) + "x" + "}".repeat(50_000);
        ConfigurationException e = assertThrows(ConfigurationException.class,
                () -> DynamicConfiguration.builder().value("k", value).build());
        assertTrue(e.getMessage().contains("'k' from values has references nested more than 32 deep"), e.getMessage());
    }

    @Test
    void referencesWithinTheLimitsStillResolve() {
        Map<String, String> values = new LinkedHashMap<>();
        for (int i = 0; i < 29; i++) {
            values.put("k" + i, "${k" + (i + 1) + "}");
        }
        values.put("k29", "${missing:${also.missing:end}}");   // 30 keys and 2 defaults deep: 32
        assertEquals("end", DynamicConfiguration.builder().values(values).build().get("k0"));
    }

    @Test
    void deeplyNestedYamlFailsInsteadOfOverflowingTheStack() throws IOException {
        Path file = write("deep.yaml", "k: " + "[".repeat(100_000) + "]".repeat(100_000) + "\n");
        ConfigurationException e = assertThrows(ConfigurationException.class, () -> build(file));
        assertTrue(e.getMessage().contains("malformed YAML (line 1, column 35: nested more than 32 deep)"), e.getMessage());

        Path json = write("deep.json", "{\"a\": ".repeat(40) + "1" + "}".repeat(40));
        String message = assertThrows(ConfigurationException.class, () -> build(json)).getMessage();
        assertTrue(message.contains("malformed JSON (line 1, column 193: nested more than 32 deep)"), message);
    }

    @Test
    void aliasesThatMultiplyFailInsteadOfExhaustingMemory() throws IOException {
        StringBuilder yaml = new StringBuilder("l0: &l0 {x: 1, y: 2}\n");
        for (int i = 1; i <= 25; i++) {
            yaml.append("l").append(i).append(": &l").append(i).append(" {a: *l").append(i - 1)
                    .append(", b: *l").append(i - 1).append(", c: *l").append(i - 1).append(", d: *l").append(i - 1)
                    .append("}\n");
        }
        ConfigurationException e = assertThrows(ConfigurationException.class, () -> build(write("laughs.yaml", yaml.toString())));
        assertTrue(e.getMessage().contains("its aliases expand it beyond"), e.getMessage());
    }

    @Test
    void aliasesToEmptyMappingsFailInsteadOfRunningForever() throws IOException {
        StringBuilder yaml = new StringBuilder("a0: &a0 {}\n");
        for (int i = 1; i <= 64; i++) {
            yaml.append("a").append(i).append(": &a").append(i).append(" [*a").append(i - 1).append(", *a")
                    .append(i - 1).append("]\n");
        }
        ConfigurationException e = assertThrows(ConfigurationException.class, () -> build(write("wide.yaml", yaml.toString())));
        assertTrue(e.getMessage().contains("its aliases"), e.getMessage());
    }

    @Test
    void aLongChainOfAliasesFailsInsteadOfOverflowingTheStack() throws IOException {
        StringBuilder yaml = new StringBuilder("a0: &a0 {}\n");
        for (int i = 1; i <= 50_000; i++) {
            yaml.append("a").append(i).append(": &a").append(i).append(" [*a").append(i - 1).append("]\n");
        }
        ConfigurationException e = assertThrows(ConfigurationException.class, () -> build(write("chain.yaml", yaml.toString())));
        assertTrue(e.getMessage().contains("its aliases nest it more than 32 deep"), e.getMessage());
    }

    @Test
    void yamlWithinTheLimitsReads() throws IOException {
        String yaml = "k: " + "[".repeat(31) + "v" + "]".repeat(31) + "\n";
        assertEquals(List.of("v"), build(write("ok.yaml", yaml)).getList("k" + "[0]".repeat(30)));
    }

    private DynamicConfiguration build(Path file) {
        return DynamicConfiguration.builder().file(file).profiles().build();
    }

    private Path write(String name, String content) throws IOException {
        return Files.writeString(dir.resolve(name), content, StandardCharsets.UTF_8);
    }
}
