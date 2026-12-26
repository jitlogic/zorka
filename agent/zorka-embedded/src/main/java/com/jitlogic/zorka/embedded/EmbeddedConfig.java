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

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.Supplier;

/**
 * The configuration of the Embedded Agent, made from its start request (Agent design § 4). Over the bundled
 * {@code zorka.properties}, in this order: {@code embedded.properties}, the defaults that depend on the host and on
 * other settings, the {@code defaults} of the request and the mapped settings.
 */
final class EmbeddedConfig {

    static final String EMBEDDED_PROPERTIES = "/com/jitlogic/zorka/embedded/embedded.properties";

    private final KeyMapping mapping;

    private final AgentConfig config;

    private EmbeddedConfig(Map<String, Object> request, Map<String, String> sysenv, Supplier<String> runtimeName) {
        Properties embedded = ZorkaConfig.defaultProperties(EMBEDDED_PROPERTIES);
        mapping = KeyMapping.of(strings(request, EmbeddedAgent.PROPERTIES),
                strings(request, EmbeddedAgent.ENVIRONMENT), embedded);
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
    }

    /**
     * @param request the start request ({@code properties}, {@code environment} and {@code defaults} are read; see
     *                {@link EmbeddedAgent})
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
        return mapping.messages();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> strings(Map<String, Object> request, String key) {
        Map<String, String> map = (Map<String, String>) request.get(key);
        return map != null ? map : Collections.<String, String>emptyMap();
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
