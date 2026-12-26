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
package com.jitlogic.zorka.instrument.agent;

import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;

/** The names of the outputs that really run, as the start line of the Embedded Agent shows them. */
public class AgentModulesOutputNamesUnitTest {

    @Test
    public void aUrlIsShownWithoutQueryAndFragment() {
        assertEquals("http://zico:8640", AgentModules.shown("http://zico:8640"));
        assertEquals("https://host:8086/a/b", AgentModules.shown("https://host:8086/a/b?u=user&p=secret"));
        assertEquals("http://host/", AgentModules.shown("http://host/?p=sec@ret"));
        assertEquals("http://host/", AgentModules.shown("http://host/#secret"));
    }

    @Test
    public void anAddressIsShownWithoutUserInfo() {
        assertEquals("127.0.0.1:2003", AgentModules.shown("127.0.0.1:2003"));
        assertEquals("host", AgentModules.shown("user:secret@host"));
        assertEquals("host/", AgentModules.shown("http://user:secret@host/"));
    }

    /** The host is the one that the HTTP client takes, whatever the user meant. */
    @Test
    public void aPathWithAnAtSignIsNotShown() {
        assertEquals("http://127.0.0.1:4", AgentModules.shown("http://127.0.0.1:4/a/@tenant/x"));
        assertEquals("http://user:12", AgentModules.shown("http://user:12/secret@host/"));
        assertEquals("http://host", AgentModules.shown("http://host/#sec@ret"));
    }

    @Test
    public void outputsAreNamedInTheOrderOfTheirCreation() {
        try (InstrumentFixture f = InstrumentFixture.builder().modules("metrics").tracer(true)
                .prop("tracer.net", "yes").prop("tracer.net.http.url", "http://127.0.0.1:1/?key=secret")
                .prop("tracer.zabbix", "yes").prop("tracer.zabbix.addr", "127.0.0.1").prop("tracer.zabbix.port", "2")
                .prop("tracer.output.zipkin", "yes").prop("tracer.output.zipkin.url", "http://127.0.0.1:3/api?key=secret")
                .prop("influxdb", "yes").prop("influxdb.url", "http://127.0.0.1:4")
                .prop("opentsdb", "yes").prop("opentsdb.url", "http://127.0.0.1:5")
                .prop("graphite", "yes").prop("graphite.addr", "127.0.0.1:6")
                .prop("prometheus.push", "yes").prop("prometheus.push.url", "http://127.0.0.1:7")
                .prop("prometheus", "yes")
                .prop("zorka.http", "yes").prop("zorka.http.addr", "127.0.0.1").prop("zorka.http.port", "0").start()) {
            assertEquals(Arrays.asList("zico http://127.0.0.1:1/", "Zabbix 127.0.0.1:2", "Zipkin http://127.0.0.1:3/api"),
                    f.module(TracerModule.class).outputNames());
            assertEquals(Arrays.asList("InfluxDB http://127.0.0.1:4", "OpenTSDB http://127.0.0.1:5",
                    "Graphite 127.0.0.1:6", "Prometheus push gateway http://127.0.0.1:7", "Prometheus"),
                    f.module(MetricsModule.class).outputNames());
        }
    }

    @Test
    public void defaultAddressesAreNamedAndAnOutputThatDoesNotRunIsNot() {
        try (InstrumentFixture f = InstrumentFixture.builder().modules("metrics").tracer(true)
                .prop("tracer.net", "yes").prop("prometheus", "yes").start()) {
            assertEquals(Collections.singletonList("zico http://127.0.0.1:8640"),
                    f.module(TracerModule.class).outputNames());
            assertEquals("Prometheus without zorka.http", Collections.emptyList(),
                    f.module(MetricsModule.class).outputNames());
        }
    }
}
