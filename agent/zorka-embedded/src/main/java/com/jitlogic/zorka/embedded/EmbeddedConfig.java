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

import com.jitlogic.zorka.common.util.ConfigLayer;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.AgentConfigProps;
import com.jitlogic.zorka.core.TraceOutputs;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * The configuration of the Embedded Agent, made from its start request (Agent design § 4). Over the bundled
 * {@code zorka.properties}, in this order: {@code embedded.properties}, the defaults that depend on the host and on
 * other settings, the {@code defaults} of the request and the mapped settings. Last it decides whether the tracer runs.
 */
final class EmbeddedConfig {

    static final String EMBEDDED_PROPERTIES = "/com/jitlogic/zorka/embedded/embedded.properties";

    /** The classes of Embedded zico, with the priority of the Agent's own: an include of the user does not win. */
    private static final List<String> TRACER_EXCLUSIONS = Collections.singletonList("100:com.jitlogic.zico.**");

    private final KeyMapping mapping;

    private final AgentConfig config;

    private final List<String> messages = new ArrayList<String>();

    private EmbeddedConfig(Map<String, Object> request, Map<String, String> sysenv, Supplier<String> runtimeName) {
        Properties embedded = ZorkaConfig.defaultProperties(EMBEDDED_PROPERTIES);
        mapping = KeyMapping.of(strings(request, EmbeddedAgent.PROPERTIES),
                strings(request, EmbeddedAgent.ENVIRONMENT), checkedLike(embedded));
        Map<String, String> defaults = strings(request, EmbeddedAgent.DEFAULTS);

        Map<String, String> computed = dependentDefaults();
        if (!defaults.containsKey(AgentConfigProps.ZORKA_HOSTNAME_PROP)
                && !mapping.keys().containsKey(AgentConfigProps.ZORKA_HOSTNAME_PROP)) {
            computed.put(AgentConfigProps.ZORKA_HOSTNAME_PROP, hostname(sysenv, runtimeName));
        }

        config = new AgentConfig(Arrays.asList(
                ConfigLayer.of(embedded),
                ConfigLayer.literal(computed),
                ConfigLayer.literal(defaults),
                ConfigLayer.literal(mapping.keys())), mapping::nameOf);
        messages.addAll(mapping.messages());
        config.setEmbedded(names(request, EmbeddedAgent.EXPECTED),
                validPatterns(names(request, EmbeddedAgent.OWN_PATHS)), TRACER_EXCLUSIONS);
        decideTracer();
    }

    /**
     * Turns the tracer on when somebody receives traces and the user has not switched it off. Written over the finished
     * configuration, as "off" also wins over a {@code true} of the user. Every reader of {@code tracer} follows.
     */
    private void decideTracer() {
        Boolean written = ZorkaConfig.boolValue(mapping.keys().get(AgentConfigProps.TRACER_PROP));
        boolean received = config.expects(AgentConfig.EXPECTED_SPANS) || config.expects(AgentConfig.EXPECTED_TRACES)
                || !TraceOutputs.configured(config).isEmpty();
        boolean on = received && !Boolean.FALSE.equals(written);
        config.setCfg(AgentConfigProps.TRACER_PROP, on ? "yes" : "no");
        if (!on && !mapping.keys().containsKey(AgentConfigProps.TRACER_TUNER_PROP)) {
            // the tuner starts its thread without asking for the tracer
            config.setCfg(AgentConfigProps.TRACER_TUNER_PROP, "no");
        }
        if (!received && Boolean.TRUE.equals(written)) {
            messages.add(config.nameOf(AgentConfigProps.TRACER_PROP) + " is true, but nothing receives traces. "
                    + "Add Micrometer Tracing, zorka-spring-zico or zorka.tracer.net.http.url.");
        }
    }

    /**
     * @param request the start request ({@code properties}, {@code environment}, {@code defaults}, {@code expected} and
     *                {@code ownPaths} are read; see {@link EmbeddedAgent})
     */
    static EmbeddedConfig from(Map<String, Object> request) {
        return from(request, System.getenv(), () -> ManagementFactory.getRuntimeMXBean().getName());
    }

    static EmbeddedConfig from(Map<String, Object> request, Map<String, String> sysenv, Supplier<String> runtimeName) {
        return new EmbeddedConfig(request, sysenv, runtimeName);
    }

    AgentConfig config() {
        return config;
    }

    /** @return finished messages about the settings, without time and level */
    List<String> messages() {
        return messages;
    }

    /**
     * @return the embedded defaults by which the settings are checked, with {@code tracer} as a boolean: it has no
     *         default, as {@link #decideTracer} sets it, and an unreadable value of it counts as not set
     */
    private static Properties checkedLike(Properties embedded) {
        Properties defaults = new Properties();
        defaults.putAll(embedded);
        defaults.setProperty(AgentConfigProps.TRACER_PROP, "no");
        return defaults;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> strings(Map<String, Object> request, String key) {
        Map<String, String> map = (Map<String, String>) request.get(key);
        return map != null ? map : Collections.<String, String>emptyMap();
    }

    @SuppressWarnings("unchecked")
    private static Set<String> names(Map<String, Object> request, String key) {
        Set<String> names = (Set<String>) request.get(key);
        return names != null ? names : Collections.<String>emptySet();
    }

    /** Leaves out what does not compile: it would stop the Module {@code http} with all its Probes. */
    private List<String> validPatterns(Set<String> patterns) {
        List<String> valid = new ArrayList<String>();
        for (String pattern : patterns) {
            try {
                if (pattern.startsWith("~")) {
                    Pattern.compile(pattern.substring(1));
                }
                valid.add(pattern);
            } catch (PatternSyntaxException e) {
                messages.add("The path pattern " + pattern + " of the application's own pages is not valid and is ignored.");
            }
        }
        return valid;
    }

    /** The defaults that depend on other settings. */
    private Map<String, String> dependentDefaults() {
        Map<String, String> computed = new HashMap<String, String>();
        if (isSet("tracer.net.http.url")) {
            computed.put("tracer.net", "yes");
        }
        if (isSet(AgentConfigProps.TRACER_TUNER_DIR_PROP)) {
            computed.put(AgentConfigProps.TRACER_TUNER_PROP, "yes");
        }
        // The logger setup has room for one output, and the console comes last: it would leave the other one empty.
        if (isOn(AgentConfigProps.ZORKA_LOG_SYSLOG_PROP)
                || isOn(AgentConfigProps.ZORKA_LOG_FILE_PROP) && isSet(AgentConfigProps.ZORKA_LOG_DIR_PROP)) {
            computed.put(AgentConfigProps.ZORKA_LOG_CONSOLE_PROP, "no");
        }
        return computed;
    }

    /** @return whether a setting of the user gives the key a value that is not blank */
    private boolean isSet(String key) {
        String value = mapping.keys().get(key);
        return value != null && !value.trim().isEmpty();
    }

    /** @return whether a setting of the user turns the key on, as {@code ZorkaConfig.boolCfg} reads it */
    private boolean isOn(String key) {
        return Boolean.TRUE.equals(ZorkaConfig.boolValue(mapping.keys().get(key)));
    }

    private static String hostname(Map<String, String> sysenv, Supplier<String> runtimeName) {
        String hostname = sysenv.get("HOSTNAME");
        if (hostname == null || hostname.isEmpty()) {
            // <pid>@<host> on the usual JVMs; no lookup of its own
            String name = runtimeName.get();
            int at = name.indexOf('@');
            hostname = at >= 0 ? name.substring(at + 1) : "";
        }
        return hostname.isEmpty() ? AgentConfigProps.ZORKA_HOSTNAME_DVAL : hostname;
    }
}
