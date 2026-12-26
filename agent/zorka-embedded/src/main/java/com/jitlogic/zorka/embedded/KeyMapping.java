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
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.AgentConfigProps;
import org.slf4j.impl.ZorkaLogLevel;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * The names of Spring properties and environment variables as Agent keys (Agent design § 4, "Key mapping"): maps them,
 * refuses what makes no sense in the Embedded Agent and remembers what the user wrote. It logs nothing.
 */
final class KeyMapping {

    private static final String PREFIX = "zorka.";

    /** The other name of the switch {@code zorka}; neither is an Agent key. */
    private static final String ENABLED = "zorka.enabled";

    private static final String VARIABLE_PREFIX = "ZORKA_";

    /** The Agent keys that have an environment variable, one per line. */
    static final String KNOWN_KEYS = "/com/jitlogic/zorka/embedded/known-keys.txt";

    /** Prefixes of maps whose names are open: a variable names such a key in lower case, with dots. */
    private static final String[] OPEN_MAPS = {
            "log.", "agent.attrs.", "metrics.filter.include.", "metrics.filter.exclude."};

    /** End of the switch of a Probe Group, {@code <group>.instrument}: open too. */
    private static final String GROUP_SWITCH = ".instrument";

    /** The obsolete names of the HTTP server's TLS keys: kept whole, so that the Agent warns about them. */
    static final String HTTPS_PREFIX = "zorka.https";

    /**
     * Every Agent key with the prefix {@code zorka.}: the name of a property is the key itself. A unit test compares
     * the list with the sources of the Agent.
     */
    static final Set<String> CLOSED_LIST = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            AgentConfigProps.ZORKA_HOSTNAME_PROP, "zorka.version", AgentConfigProps.ZORKA_PREFIX_PROP,
            "zorka.diagnostics", AgentConfigProps.ZORKA_DIAGNOSTICS_MBEAN, "zorka.mbs.autoregister",
            AgentConfigProps.EXT_DIR_PROP, "zorka.scripts.dir",

            AgentConfigProps.ZORKA_LOG_CONSOLE_PROP, AgentConfigProps.ZORKA_LOG_DIR_PROP, "zorka.log.exceptions",
            AgentConfigProps.ZORKA_LOG_FILE_PROP, AgentConfigProps.ZORKA_LOG_FILE_NUM_PROP,
            AgentConfigProps.ZORKA_LOG_FILE_NAME_PROP, AgentConfigProps.ZORKA_LOG_FILE_SIZE_PROP,
            AgentConfigProps.ZORKA_LOG_FSYNC_PROP, AgentConfigProps.ZORKA_LOG_LEVEL_PROP,
            AgentConfigProps.ZORKA_LOG_SYSLOG_PROP, AgentConfigProps.ZORKA_LOG_SYSLOG_ADDR_PROP,
            AgentConfigProps.ZORKA_LOG_SYSLOG_FACILITY_PROP,

            "zorka.http", "zorka.http.addr", "zorka.http.port", "zorka.http.tls",
            "zorka.http.keystore", "zorka.http.keystore.pass", "zorka.http.keystore.type",
            "zorka.http.truststore", "zorka.http.truststore.pass", "zorka.http.truststore.type",

            AgentConfigProps.ZORKA_REQ_QUEUE_PROP, AgentConfigProps.ZORKA_REQ_THREADS_PROP,
            AgentConfigProps.ZORKA_REQ_TIMEOUT_PROP,

            "zorka.retransform.match.methods", "zorka.spy.compute.frames", "zorka.spy.custom.resolver",
            "zorka.spy.expanded.frames")));

    private static final String STANDALONE_SETTING = " is a setting of the standalone agent and is ignored.";

    /** Names that have no effect, each with what its message says after the name. */
    static final Map<String, String> REFUSED;

    static {
        Map<String, String> refused = new HashMap<String, String>();
        refused.put("zorka.include", " is not supported here. Use spring.config.import.");
        refused.put(AgentConfigProps.ZORKA_HOME_DIR_PROP, STANDALONE_SETTING);
        refused.put("zorka.agent.jar", STANDALONE_SETTING);
        REFUSED = Collections.unmodifiableMap(refused);
    }

    /** Agent key to value. */
    private final Map<String, String> keys = new HashMap<String, String>();

    /** Agent key to the name the user wrote, also for a setting that was dropped. */
    private final Map<String, String> names = new HashMap<String, String>();

    private final List<String> messages = new ArrayList<String>();

    /** The defaults that tell the kind of a key: see {@link #checked}. */
    private final Properties embedded;

    private KeyMapping(Properties embedded) {
        this.embedded = embedded;
    }

    /**
     * @param properties  {@code zorka.*} names as written
     * @param environment {@code ZORKA_*} variables; a property wins over a variable for the same key
     * @param embedded    the defaults of the Embedded Agent that tell which keys are booleans or whole numbers:
     *                    {@code embedded.properties}, and what {@link EmbeddedConfig} adds for {@code tracer}
     */
    static KeyMapping of(Map<String, String> properties, Map<String, String> environment, Properties embedded) {
        KeyMapping mapping = new KeyMapping(embedded);
        mapping.add(properties, KeyMapping::agentKey, REFUSED);
        if (!environment.isEmpty()) {
            Map<String, String> known = knownVariables();
            Map<String, String> refused = new HashMap<String, String>();
            for (Map.Entry<String, String> e : REFUSED.entrySet()) {
                refused.put(variableName(e.getKey()), e.getValue());
            }
            mapping.add(environment, name -> variableKey(name, known), refused);
        }
        return mapping;
    }

    /** @return the Agent key that the property sets; null when nothing of it reaches the Agent */
    static String agentKey(String name) {
        if (!name.startsWith(PREFIX) || name.length() == PREFIX.length() || name.equals(ENABLED)
                || name.startsWith(EmbeddedAgent.ADAPTER_PREFIX) || REFUSED.containsKey(name)) {
            return null;
        }
        return CLOSED_LIST.contains(name) || name.startsWith(HTTPS_PREFIX) ? name : name.substring(PREFIX.length());
    }

    /** @return the name of the property that sets the Agent key */
    static String propertyName(String key) {
        return key.startsWith(PREFIX) ? key : PREFIX + key;
    }

    /** @return the environment variable that stands for the property */
    static String variableName(String property) {
        return property.toUpperCase(Locale.ROOT).replace('.', '_');
    }

    /**
     * @param known environment variable of each known key to that key
     * @return the Agent key that the variable sets: a known key, else a key of an open map; null when it sets none
     */
    private static String variableKey(String name, Map<String, String> known) {
        // first of all: an adapter's variable may look like the switch of a Probe Group
        if (!name.startsWith(VARIABLE_PREFIX) || name.equals(variableName(ENABLED))
                || name.startsWith(variableName(EmbeddedAgent.ADAPTER_PREFIX))) {
            return null;
        }
        String key = known.get(name);
        if (key != null) {
            return key;
        }
        String rest = name.substring(VARIABLE_PREFIX.length()).toLowerCase(Locale.ROOT).replace('_', '.');
        for (String map : OPEN_MAPS) {
            if (rest.startsWith(map) && rest.length() > map.length()) {
                return rest;
            }
        }
        return rest.endsWith(GROUP_SWITCH) && rest.length() > GROUP_SWITCH.length() ? rest : null;
    }

    private static Map<String, String> knownVariables() {
        Map<String, String> known = new HashMap<String, String>();
        try (InputStream is = AgentResources.open(KNOWN_KEYS)) {
            if (is == null) {
                throw new IllegalStateException("Resource " + KNOWN_KEYS + " is missing");
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
            for (String key = reader.readLine(); key != null; key = reader.readLine()) {
                known.put(variableName(propertyName(key)), key);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return known;
    }

    /** @return the Agent keys that are set, with their values */
    Map<String, String> keys() {
        return keys;
    }

    /** @return finished messages without time and level */
    List<String> messages() {
        return messages;
    }

    /** @return the name to show for the Agent key: what the user wrote, else its property */
    String nameOf(String key) {
        String name = names.get(key);
        return name != null ? name : propertyName(key);
    }

    /**
     * Adds the settings of one source, leaving the keys that an earlier source has set.
     *
     * @param keyOf   name to the Agent key it sets, or null
     * @param refused names of this source that are refused, each with the text of its message after the name
     */
    private void add(Map<String, String> settings, Function<String, String> keyOf, Map<String, String> refused) {
        Map<String, String> chosen = new HashMap<String, String>();   // Agent key to name
        Map<String, String> notes = new TreeMap<String, String>();    // name to message
        for (Map.Entry<String, String> e : new TreeMap<String, String>(settings).entrySet()) {
            String name = e.getKey();
            if (e.getValue() == null) {
                continue;
            }
            String refusal = refused.get(name);
            if (refusal != null) {
                notes.put(name, name + refusal);
                continue;
            }
            String key = keyOf.apply(name);
            if (key == null || names.containsKey(key)) {
                continue;
            }
            // two names for one key: the shorter one wins
            String other = chosen.get(key);
            if (other == null || name.length() < other.length()) {
                chosen.put(key, name);
            }
        }
        for (Map.Entry<String, String> e : chosen.entrySet()) {
            String key = e.getKey(), name = e.getValue();
            names.put(key, name);
            String value = checked(key, name, settings.get(name), notes);
            if (value != null) {
                keys.put(key, value);
            }
        }
        messages.addAll(notes.values());
    }

    /**
     * A log level must be one that the logger setup takes. A key whose embedded default reads as a boolean or as a whole
     * number must hold the same: a Module falls back to the default in its code, which is the Standalone Agent's, so an
     * unreadable value must not replace the embedded one. The embedded default alone tells the kind of the key. For
     * {@code tracer}, which has none, {@link EmbeddedConfig} passes one for this check only. A key that is read with
     * {@code kiloCfg} ({@code 4m}), or a text that looks like a boolean, needs a rule of its own here.
     *
     * @return the value to hand on; null when the setting is dropped, counted and noted
     */
    private String checked(String key, String name, String value, Map<String, String> notes) {
        if ("log".equals(key) || key.startsWith("log.") || AgentConfigProps.ZORKA_LOG_LEVEL_PROP.equals(key)) {
            // the logger setup throws on anything else
            String level = ZorkaLogLevel.loggerLevelName(value);
            if (level == null) {
                drop(notes, name, name + " has no valid log level: " + shown(value)
                        + ". Use TRACE, DEBUG, INFO, WARN or ERROR.");
            }
            return level;
        }
        if (AgentConfigProps.TRACER_TYPE_PROP.equals(key)
                && AgentConfigProps.TRACER_TYPE_STREAMING.equalsIgnoreCase(value.trim())) {
            drop(notes, name, name + "=" + value.trim()
                    + " is not supported here, because zico does not support it yet.");
            return null;
        }
        String fallback = embedded.getProperty(key);
        if (fallback != null) {
            if (ZorkaConfig.boolValue(fallback) != null && ZorkaConfig.boolValue(value) == null) {
                drop(notes, name, name + " has no valid value: " + shown(value) + ". Use true or false.");
                return null;
            }
            if (isWholeNumber(fallback) && !isWholeNumber(value)) {
                drop(notes, name, name + " has no valid value: " + shown(value) + ". Use a whole number.");
                return null;
            }
        }
        return value;
    }

    /** @return whether {@code ZorkaConfig.longCfg} reads the value */
    private static boolean isWholeNumber(String value) {
        try {
            Long.parseLong(value.trim());
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** @return the value as a message shows it */
    private static String shown(String value) {
        return value.trim().isEmpty() ? "(empty)" : value;
    }

    private static void drop(Map<String, String> notes, String name, String why) {
        notes.put(name, why + " The setting is ignored.");
        AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
    }
}
