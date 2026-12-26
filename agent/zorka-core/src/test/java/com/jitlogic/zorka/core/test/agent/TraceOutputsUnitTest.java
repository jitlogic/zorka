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
package com.jitlogic.zorka.core.test.agent;

import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.TraceOutputs;
import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;

import static org.junit.Assert.assertEquals;

/** Which outputs of traces a configuration turns on; the defaults are those of the Standalone Agent. */
public class TraceOutputsUnitTest {

    /** With {@code tracer.net} off, unless the settings turn it on. */
    private static void assertConfigured(Set<String> expected, String... settings) {
        Properties props = new Properties();
        props.setProperty("tracer.net", "no");
        for (int i = 0; i < settings.length; i += 2) {
            props.setProperty(settings[i], settings[i + 1]);
        }
        assertEquals(Arrays.toString(settings), expected, TraceOutputs.configured(new AgentConfig(props)));
    }

    private static Set<String> set(String... names) {
        return new HashSet<String>(Arrays.asList(names));
    }

    @Test
    public void aDefaultConfigurationSendsToZicoOnly() {
        assertEquals(set("zico"), TraceOutputs.configured(new AgentConfig(new Properties())));
    }

    @Test
    public void eachOutputHasItsOwnSwitch() {
        assertConfigured(set());
        assertConfigured(set("zico"), "tracer.net", "yes");
        assertConfigured(set("zabbix"), "tracer.zabbix", "yes");
        assertConfigured(set("zipkin"), "tracer.output.zipkin", "yes");
        assertConfigured(set("tuner"), "tracer.tuner.dir", "/var/tuner");
        assertConfigured(set("zico", "zabbix", "zipkin", "tuner"), "tracer.net", "yes", "tracer.zabbix", "yes",
                "tracer.output.zipkin", "yes", "tracer.tuner.dir", "/var/tuner");
    }

    @Test
    public void anotherProtocolOrFormatIsNoOutput() {
        assertConfigured(set("zico"), "tracer.net", "yes", "tracer.net.protocol", "CBOR");
        assertConfigured(set(), "tracer.net", "yes", "tracer.net.protocol", "zorka");
        assertConfigured(set("zipkin"), "tracer.output.zipkin", "yes", "tracer.output.zipkin.format", "json");
        assertConfigured(set(), "tracer.output.zipkin", "yes", "tracer.output.zipkin.format", "proto");
    }

    @Test
    public void theTunerNeedsADirectoryAndItsSwitch() {
        assertConfigured(set(), "tracer.tuner", "yes");
        assertConfigured(set(), "tracer.tuner", "yes", "tracer.tuner.dir", " ");
        assertConfigured(set(), "tracer.tuner", "no", "tracer.tuner.dir", "/var/tuner");
    }

    @Test
    public void metricsAndDistributedTracingAreNoOutputs() {
        assertConfigured(set(), "metrics", "yes", "prometheus", "yes", "tracer.distributed", "yes", "tracer", "yes");
    }
}
