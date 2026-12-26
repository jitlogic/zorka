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
package com.jitlogic.zorka.core;

import com.jitlogic.zorka.common.util.ZorkaConfig;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Which outputs of traces the configuration turns on. The Module {@code tracer} creates its outputs by the same
 * conditions. None of them asks whether the tracer itself is on.
 */
public final class TraceOutputs {

    /** An external zico. */
    public static final String ZICO = "zico";

    public static final String ZABBIX = "zabbix";

    public static final String ZIPKIN = "zipkin";

    /** The directory to which the tracer tuner writes. */
    public static final String TUNER = "tuner";

    private TraceOutputs() {
    }

    /** @return those of {@link #ZICO}, {@link #ZABBIX}, {@link #ZIPKIN} and {@link #TUNER} that are on */
    public static Set<String> configured(AgentConfig config) {
        Set<String> outputs = new LinkedHashSet<String>();
        if (zico(config)) {
            outputs.add(ZICO);
        }
        if (zabbix(config)) {
            outputs.add(ZABBIX);
        }
        if (zipkin(config)) {
            outputs.add(ZIPKIN);
        }
        if (tuner(config)) {
            outputs.add(TUNER);
        }
        return Collections.unmodifiableSet(outputs);
    }

    public static boolean zico(ZorkaConfig config) {
        return config.boolCfg("tracer.net", true)
                && "cbor".equalsIgnoreCase(config.stringCfg("tracer.net.protocol", "cbor"));
    }

    public static boolean zabbix(ZorkaConfig config) {
        return config.boolCfg("tracer.zabbix", false);
    }

    public static boolean zipkin(ZorkaConfig config) {
        return config.boolCfg("tracer.output.zipkin", false)
                && "json".equals(config.stringCfg("tracer.output.zipkin.format", "json"));
    }

    public static boolean tuner(ZorkaConfig config) {
        return config.hasCfg(AgentConfigProps.TRACER_TUNER_DIR_PROP)
                && config.boolCfg(AgentConfigProps.TRACER_TUNER_PROP, AgentConfigProps.TRACER_TUNER_DEFV);
    }
}
