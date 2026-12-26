/*
 * Copyright 2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.jitlogic.zorka.embedded;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.util.AgentResources;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

import static org.junit.Assert.*;

/** Mapping of the names of Spring properties and environment variables to Agent keys (Agent design § 4). */
public class KeyMappingUnitTest {

    private static final Map<String, String> NONE = Collections.emptyMap();

    /** No embedded default, so no value is checked against one: EmbeddedConfigUnitTest does that. */
    private static final Properties NO_DEFAULTS = new Properties();

    private static Map<String, String> map(String... kv) {
        return ZorkaUtil.map((Object[]) kv);
    }

    private static KeyMapping properties(String... kv) {
        return KeyMapping.of(map(kv), NONE, NO_DEFAULTS);
    }

    private static KeyMapping variables(String... kv) {
        return KeyMapping.of(NONE, map(kv), NO_DEFAULTS);
    }

    /** The examples of Agent design § 4 but 16: property, value, Agent key. */
    private static final String[][] PROPERTY_EXAMPLES = {
            {"zorka.tracer", "false", "tracer"},
            {"zorka.tracer.net.http.url", "http://zico:8640", "tracer.net.http.url"},
            {"zorka.log", "INFO", "log"},
            {"zorka.log.com.example.MyClass", "DEBUG", "log.com.example.MyClass"},
            {"zorka.log.file", "true", "zorka.log.file"},
            {"zorka.log.file.size", "8m", "zorka.log.file.size"},
            {"zorka.http", "true", "zorka.http"},
            {"zorka.http.trace.exclude", "/health,~/static/.*", "http.trace.exclude"},
            {"zorka.http.tls", "true", "zorka.http.tls"},
            {"zorka.agent.attrs.env", "PROD", "agent.attrs.env"},
            {"zorka.spy.dump", "~com.example.*", "spy.dump"},
            {"zorka.spy.compute.frames", "false", "zorka.spy.compute.frames"},
            {"zorka.syslog", "true", "syslog"},
            {"zorka.hostname", "orders-1", "zorka.hostname"},
            {"zorka.spring.startup.instrument", "false", "spring.startup.instrument"},
    };

    @Test
    public void examplesAsProperties() {
        for (String[] e : PROPERTY_EXAMPLES) {
            KeyMapping mapping = properties(e[0], e[1]);

            assertEquals(e[0], map(e[2], e[1]), mapping.keys());
            assertEquals(e[0], Collections.emptyList(), mapping.messages());
            assertEquals(e[0], mapping.nameOf(e[2]));
        }
    }

    @Test
    public void switchAndAdapterKeysReachTheAgentInNoForm() {
        KeyMapping mapping = properties("zorka", "true", "zorka.enabled", "true", "zorka.", "x",
                "zorka.adapter.runtime.dir", "/var/tmp", "zorka.adapter.instrument", "no", "spring.tracer", "yes",
                "zorka.tracer", null);

        assertEquals(Collections.emptyMap(), mapping.keys());
        assertEquals(Collections.emptyList(), mapping.messages());
    }

    @Test
    public void settingsOfOtherPlacesGiveOneMessageEach() {
        KeyMapping mapping = properties("zorka.include", "/x.properties", "zorka.home.dir", "/opt/zorka",
                "zorka.agent.jar", "/opt/zorka/zorka.jar");

        assertEquals(Collections.emptyMap(), mapping.keys());
        assertEquals(Arrays.asList(
                "zorka.agent.jar is a setting of the standalone agent and is ignored.",
                "zorka.home.dir is a setting of the standalone agent and is ignored.",
                "zorka.include is not supported here. Use spring.config.import."), mapping.messages());
    }

    @Test
    public void unknownNamesArePassedOnWithoutAMessage() {
        KeyMapping mapping = properties("zorka.my.extension.key", "x", "zorka.enabled.extra", "y");

        assertEquals(map("my.extension.key", "x", "enabled.extra", "y"), mapping.keys());
        assertEquals(Collections.emptyList(), mapping.messages());
    }

    @Test
    public void namesThatBeginWithHttpsKeepThePrefix() {
        KeyMapping mapping = properties("zorka.https", "true", "zorka.https.port", "8643");

        assertEquals(map("zorka.https", "true", "zorka.https.port", "8643"), mapping.keys());
        assertEquals(Collections.emptyList(), mapping.messages());
    }

    @Test
    public void ofTwoNamesForOneKeyTheShorterWins() {
        for (KeyMapping mapping : Arrays.asList(
                properties("zorka.hostname", "short", "zorka.zorka.hostname", "long"),
                properties("zorka.zorka.hostname", "long", "zorka.hostname", "short"))) {
            assertEquals(map("zorka.hostname", "short"), mapping.keys());
            assertEquals("zorka.hostname", mapping.nameOf("zorka.hostname"));
        }

        KeyMapping alone = properties("zorka.zorka.hostname", "long");

        assertEquals(map("zorka.hostname", "long"), alone.keys());
        assertEquals("zorka.zorka.hostname", alone.nameOf("zorka.hostname"));
    }

    @Test
    public void aKeyThatNobodyWroteIsShownAsItsProperty() {
        KeyMapping mapping = properties();

        assertEquals("zorka.tracer.net.http.url", mapping.nameOf("tracer.net.http.url"));
        assertEquals("zorka.log.dir", mapping.nameOf("zorka.log.dir"));
    }

    @Test
    public void streamingTracerIsRefused() {
        for (String value : Arrays.asList("streaming", "STREAMING", " Streaming ")) {
            KeyMapping mapping = properties("zorka.tracer.type", value);

            assertEquals(value, Collections.emptyMap(), mapping.keys());
            assertEquals(Collections.singletonList("zorka.tracer.type=" + value.trim()
                    + " is not supported here, because zico does not support it yet. The setting is ignored."),
                    mapping.messages());
        }

        KeyMapping local = properties("zorka.tracer.type", "local");

        assertEquals(map("tracer.type", "local"), local.keys());
        assertEquals(Collections.emptyList(), local.messages());
    }

    @Test
    public void messagesAreInTheOrderOfTheNames() {
        KeyMapping mapping = properties("zorka.tracer.type", "streaming", "zorka.include", "x",
                "zorka.agent.jar", "y");

        assertEquals(Arrays.asList(
                "zorka.agent.jar is a setting of the standalone agent and is ignored.",
                "zorka.include is not supported here. Use spring.config.import.",
                "zorka.tracer.type=streaming is not supported here, because zico does not support it yet. "
                        + "The setting is ignored."), mapping.messages());
    }

    /** The environment variable column of the examples of Agent design § 4 but 16: variable, Agent key. */
    private static final String[][] VARIABLE_EXAMPLES = {
            {"ZORKA_TRACER", "tracer"},
            {"ZORKA_TRACER_NET_HTTP_URL", "tracer.net.http.url"},
            {"ZORKA_LOG", "log"},
            {"ZORKA_LOG_COM_EXAMPLE", "log.com.example"},
            {"ZORKA_LOG_FILE", "zorka.log.file"},
            {"ZORKA_LOG_FILE_SIZE", "zorka.log.file.size"},
            {"ZORKA_HTTP", "zorka.http"},
            {"ZORKA_HTTP_TRACE_EXCLUDE", "http.trace.exclude"},
            {"ZORKA_HTTP_TLS", "zorka.http.tls"},
            {"ZORKA_AGENT_ATTRS_ENV", "agent.attrs.env"},
            {"ZORKA_SPY_DUMP", "spy.dump"},
            {"ZORKA_SPY_COMPUTE_FRAMES", "zorka.spy.compute.frames"},
            {"ZORKA_SYSLOG", "syslog"},
            {"ZORKA_HOSTNAME", "zorka.hostname"},
            {"ZORKA_SPRING_STARTUP_INSTRUMENT", "spring.startup.instrument"},
    };

    @Test
    public void examplesAsEnvironmentVariables() {
        for (String[] e : VARIABLE_EXAMPLES) {
            KeyMapping mapping = variables(e[0], "INFO");

            assertEquals(e[0], map(e[1], "INFO"), mapping.keys());
            assertEquals(e[0], Collections.emptyList(), mapping.messages());
            assertEquals(e[0], mapping.nameOf(e[1]));
        }
    }

    @Test
    public void variablesOfKnownKeysAndOfOpenMaps() {
        KeyMapping mapping = variables(
                "ZORKA_ZABBIX_ACTIVE_HOST_METADATA", "a",
                "ZORKA_AGENT_ATTRS_LOCAL_SERVICE", "b",
                "ZORKA_METRICS_FILTER_INCLUDE_JVM", "c",
                "ZORKA_METRICS_FILTER_EXCLUDE_JVM_GC", "d",
                "ZORKA_JDBC_INSTRUMENT", "e",
                "ZORKA_JMS_KAFKA_INSTRUMENT", "f");

        assertEquals(map("zabbix.active.host_metadata", "a", "agent.attrs.local.service", "b",
                "metrics.filter.include.jvm", "c", "metrics.filter.exclude.jvm.gc", "d",
                "jdbc.instrument", "e", "jms.kafka.instrument", "f"), mapping.keys());
    }

    @Test
    public void variablesOfTheEjbParameterExclusions() {
        KeyMapping mapping = variables("ZORKA_EJB_PARAMS_EXCLUDE", "a", "ZORKA_EJB_PARAMS_EXCLUDE_BEANS", "b");

        assertEquals(map("ejb.params.exclude", "a", "ejb.params.exclude.beans", "b"), mapping.keys());
    }

    @Test
    public void unknownVariablesAreIgnoredWithoutAMessage() {
        KeyMapping mapping = variables("ZORKA_KVK", "a=b", "ZORKA_PORT", "tcp://10.0.0.1:8640", "ZORKA_LOG_", "x",
                "ZORKA_AGENT_ATTRS_", "x", "ZORKA__INSTRUMENT", "x", "ZORKA_", "x", "ZORKA", "true",
                "ZORKA_NO_SUCH_KEY", "x", "OTHER_TRACER", "x", "ZORKA_TRACER", null);

        assertEquals(Collections.emptyMap(), mapping.keys());
        assertEquals(Collections.emptyList(), mapping.messages());
    }

    @Test
    public void switchAndAdapterVariablesReachTheAgentInNoForm() {
        KeyMapping mapping = variables("ZORKA_ENABLED", "true", "ZORKA_ADAPTER_RUNTIME_DIR", "/var/tmp",
                "ZORKA_ADAPTER_INSTRUMENT", "no");

        assertEquals(Collections.emptyMap(), mapping.keys());
        assertEquals(Collections.emptyList(), mapping.messages());
    }

    @Test
    public void variablesOfSettingsOfOtherPlacesGiveOneMessageEachAfterThoseOfProperties() {
        KeyMapping mapping = KeyMapping.of(map("zorka.include", "x"),
                map("ZORKA_INCLUDE", "x", "ZORKA_HOME_DIR", "y", "ZORKA_AGENT_JAR", "z"), NO_DEFAULTS);

        assertEquals(Collections.emptyMap(), mapping.keys());
        assertEquals(Arrays.asList(
                "zorka.include is not supported here. Use spring.config.import.",
                "ZORKA_AGENT_JAR is a setting of the standalone agent and is ignored.",
                "ZORKA_HOME_DIR is a setting of the standalone agent and is ignored.",
                "ZORKA_INCLUDE is not supported here. Use spring.config.import."), mapping.messages());
    }

    @Test
    public void aPropertyWinsOverAVariable() {
        KeyMapping mapping = KeyMapping.of(map("zorka.zorka.hostname", "property", "zorka.tracer", "yes"),
                map("ZORKA_HOSTNAME", "variable", "ZORKA_TRACER", "no", "ZORKA_LOG_FILE", "true"), NO_DEFAULTS);

        assertEquals(map("zorka.hostname", "property", "tracer", "yes", "zorka.log.file", "true"), mapping.keys());
        assertEquals("zorka.zorka.hostname", mapping.nameOf("zorka.hostname"));
        assertEquals("zorka.tracer", mapping.nameOf("tracer"));
        assertEquals("ZORKA_LOG_FILE", mapping.nameOf("zorka.log.file"));
    }

    @Test
    public void streamingTracerFromAVariableIsRefused() {
        KeyMapping mapping = variables("ZORKA_TRACER_TYPE", "streaming");

        assertEquals(Collections.emptyMap(), mapping.keys());
        assertEquals(Collections.singletonList("ZORKA_TRACER_TYPE=streaming is not supported here, "
                + "because zico does not support it yet. The setting is ignored."), mapping.messages());
    }

    @Test
    public void knownKeysAreReadOnlyForVariables() {
        AgentResources.setSource(path -> {
            throw new AssertionError("read: " + path);
        });
        try {
            assertEquals(map("tracer", "yes"), properties("zorka.tracer", "yes").keys());
        } finally {
            AgentResources.setSource(null);
        }
    }

    private static long configErrors() {
        return AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
    }

    private static final String[][] LEVEL_KEYS = {
            // property, variable, Agent key
            {"zorka.log", "ZORKA_LOG", "log"},
            {"zorka.log.com.example", "ZORKA_LOG_COM_EXAMPLE", "log.com.example"},
            {"zorka.log.level", "ZORKA_LOG_LEVEL", "zorka.log.level"},
    };

    @Test
    public void invalidLogLevelsAreDroppedCountedAndReported() {
        for (String[] key : LEVEL_KEYS) {
            for (String value : Arrays.asList("LOUD", "fatal", "FATAL", "4m", "", "  ")) {
                for (String name : Arrays.asList(key[0], key[1])) {
                    long errors = configErrors();

                    KeyMapping mapping = name.equals(key[0]) ? properties(name, value) : variables(name, value);

                    assertEquals(name, Collections.emptyMap(), mapping.keys());
                    assertEquals(Collections.singletonList(name + " has no valid log level: "
                            + (value.trim().isEmpty() ? "(empty)" : value)
                            + ". Use TRACE, DEBUG, INFO, WARN or ERROR. The setting is ignored."), mapping.messages());
                    assertEquals(name, errors + 1, configErrors());
                }
            }
        }
    }

    @Test
    public void validLogLevelsAreHandedOnInUpperCaseWhateverTheLocaleIs() {
        Locale locale = Locale.getDefault();
        try {
            Locale.setDefault(new Locale("tr", "TR"));
            for (String[] key : LEVEL_KEYS) {
                for (String value : Arrays.asList("debug", " info ", "Warn")) {
                    KeyMapping mapping = variables(key[1], value);

                    assertEquals(map(key[2], value.trim().toUpperCase(Locale.ROOT)), mapping.keys());
                    assertEquals(Collections.emptyList(), mapping.messages());
                }
            }
        } finally {
            Locale.setDefault(locale);
        }
    }

    @Test
    public void aDroppedPropertyIsNotReplacedByTheVariable() {
        KeyMapping mapping = KeyMapping.of(map("zorka.log", "LOUD"), map("ZORKA_LOG", "DEBUG"), NO_DEFAULTS);

        assertEquals(Collections.emptyMap(), mapping.keys());
        assertEquals(1, mapping.messages().size());
    }

    @Test
    public void refusedTracerTypeIsCounted() {
        long errors = configErrors();

        properties("zorka.tracer.type", "streaming");

        assertEquals(errors + 1, configErrors());

        properties("zorka.tracer.type", "local", "zorka.include", "x");

        assertEquals(errors + 1, configErrors());
    }
}
