package com.jitlogic.zico.app.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.console.UiSettings;
import java.io.InputStream;
import java.lang.reflect.RecordComponent;
import java.net.URL;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The hand-written metadata of {@code zico.ui.*} against the record that the keys are bound into. */
class UiSettingsMetadataTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void namesAndDefaultsAreThoseOfUiSettings() throws Exception {
        UiSettings defaults = new UiSettings(null, null, null);
        Map<String, JsonNode> expected = new TreeMap<>();
        for (RecordComponent component : UiSettings.class.getRecordComponents()) {
            String key = component.getName().replaceAll("([A-Z])", "-$1").toLowerCase(Locale.ROOT);
            expected.put("zico.ui." + key, JSON.valueToTree(component.getAccessor().invoke(defaults)));
        }

        Map<String, JsonNode> declared = new TreeMap<>();
        for (URL url : Collections.list(getClass().getClassLoader()
                .getResources("META-INF/spring-configuration-metadata.json"))) {
            try (InputStream in = url.openStream()) {
                for (JsonNode property : JSON.readTree(in).path("properties")) {
                    String name = property.path("name").asString("");
                    if (name.startsWith("zico.ui.")) {
                        declared.put(name, property.path("defaultValue"));
                    }
                }
            }
        }

        assertThat(declared).isEqualTo(expected);
    }
}
