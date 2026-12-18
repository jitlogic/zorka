package com.jitlogic.zico.app;

import java.io.InputStream;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Compares the {@code zico.*} keys declared in Spring configuration metadata with what the README documents. */
final class ReadmeConfigKeys {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private ReadmeConfigKeys() {}

    /** Names of all {@code properties[]} starting with {@code zico.} in one {@code spring-configuration-metadata.json}. */
    static Set<String> zicoKeys(InputStream metadataJson) {
        Set<String> keys = new TreeSet<>();
        for (JsonNode property : JSON.readTree(metadataJson).path("properties")) {
            String name = property.path("name").asString("");
            if (name.startsWith("zico.")) {
                keys.add(name);
            }
        }
        return keys;
    }

    /** The keys that do not appear in {@code readmeText} as {@code `name`}, sorted. */
    static List<String> missing(Set<String> keys, String readmeText) {
        return new TreeSet<>(keys).stream().filter(key -> !readmeText.contains("`" + key + "`")).toList();
    }
}
