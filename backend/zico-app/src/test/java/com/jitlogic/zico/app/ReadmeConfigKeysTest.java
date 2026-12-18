package com.jitlogic.zico.app;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/** Every {@code zico.*} configuration key must be documented in README.md. */
class ReadmeConfigKeysTest {

    private static final String SAMPLE_METADATA = """
            {"groups": [{"name": "zico.example"}],
             "properties": [
               {"name": "zico.example.key", "type": "java.lang.String"},
               {"name": "zico.example.size", "type": "org.springframework.util.unit.DataSize"},
               {"name": "server.port", "type": "java.lang.Integer"}]}
            """;

    @Test
    void zicoKeysListsOnlyPropertiesUnderZico() throws Exception {
        assertThat(keysOf(SAMPLE_METADATA)).containsExactly("zico.example.key", "zico.example.size");
    }

    @Test
    void missingReportsKeysAbsentFromTheReadme() {
        String readme = "| `zico.example.size` | 1GB | Size. |";

        assertThat(ReadmeConfigKeys.missing(Set.of("zico.example.key", "zico.example.size"), readme))
                .containsExactly("zico.example.key");
    }

    @Test
    void aKeyMentionedOnlyAsAPrefixOfAnotherKeyIsStillMissing() {
        String readme = "`zico.example.key.longer`";

        assertThat(ReadmeConfigKeys.missing(Set.of("zico.example.key"), readme))
                .containsExactly("zico.example.key");
    }

    @Test
    void aKeyWithoutBackticksIsMissing() {
        assertThat(ReadmeConfigKeys.missing(Set.of("zico.example.key"), "zico.example.key"))
                .containsExactly("zico.example.key");
    }

    @Test
    void readmeDocumentsEveryZicoKeyOnTheClasspath() throws Exception {
        Set<String> keys = new TreeSet<>();
        for (URL url : Collections.list(getClass().getClassLoader()
                .getResources("META-INF/spring-configuration-metadata.json"))) {
            try (InputStream in = url.openStream()) {
                keys.addAll(ReadmeConfigKeys.zicoKeys(in));
            }
        }
        String readme = Files.readString(Path.of("../README.md"));

        assertThat(ReadmeConfigKeys.missing(keys, readme))
                .as("zico.* keys missing from README.md (add a row to its Configuration table)")
                .isEmpty();
    }

    private static Set<String> keysOf(String json) throws Exception {
        return ReadmeConfigKeys.zicoKeys(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }
}
