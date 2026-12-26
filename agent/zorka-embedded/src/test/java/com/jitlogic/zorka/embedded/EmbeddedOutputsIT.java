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

import com.example.embedded.StartApp;
import org.junit.Test;

import java.util.List;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

/** What the packaged Runtime says about its outputs, and that it instruments whatever they are. */
public class EmbeddedOutputsIT {

    private static EmbeddedFork fork(String name) throws Exception {
        return new EmbeddedFork("outputs-" + name, StartApp.class);
    }

    private static List<String> linesWith(EmbeddedFork.Run run, String text) {
        return run.zorkaLines().stream().filter(l -> l.contains(text)).collect(Collectors.toList());
    }

    /** The Agent runs, its Probes count, and its start line ends in this text. */
    private static void assertOutputs(EmbeddedFork.Run run, String expected) {
        run.assertValue("counted", "3");
        assertStartLine(run, expected);
    }

    /** The Agent runs, and its start line ends in this text. */
    private static void assertStartLine(EmbeddedFork.Run run, String expected) {
        run.assertValue("reason", "null");
        List<String> lines = linesWith(run, " started in ");
        assertEquals("start lines\n" + run.diag, 1, lines.size());
        assertEquals(run.diag, expected, lines.get(0).replaceFirst(".* started in \\d+ ms\\. ", ""));
    }

    @Test
    public void expectedOutputsAreNamed() throws Exception {
        EmbeddedFork.Run run = fork("expected").request("expected", "spans,traces,metrics").run();

        assertOutputs(run, "Traces to: Micrometer Tracing, Embedded zico. Metrics to: Micrometer.");
        assertEquals(run.diag, 0, linesWith(run, " WARN ").size() + linesWith(run, " ERROR ").size());
    }

    @Test
    public void configuredOutputsAreNamedBeforeTheExpectedOnesWithoutCredentials() throws Exception {
        EmbeddedFork.Run run = fork("configured").request("expected", "spans,metrics")
                .property("zorka.tracer.net.http.url", "http://127.0.0.1:1/zico?key=secret")
                .property("zorka.tracer.zabbix", "true").property("zorka.tracer.zabbix.port", "2")
                .property("zorka.tracer.output.zipkin", "true")
                .property("zorka.tracer.output.zipkin.url", "http://127.0.0.1:3/api/v2/spans")
                .property("zorka.tracer.tuner.dir", "tuner")
                .property("zorka.influxdb", "true").property("zorka.influxdb.url", "http://127.0.0.1:4")
                .property("zorka.graphite", "true").property("zorka.graphite.addr", "127.0.0.1:5").run();

        assertOutputs(run, "Traces to: zico http://127.0.0.1:1/zico, Zabbix 127.0.0.1:2, "
                + "Zipkin http://127.0.0.1:3/api/v2/spans, Micrometer Tracing, tuner tuner. "
                + "Metrics to: InfluxDB http://127.0.0.1:4, Graphite 127.0.0.1:5, Micrometer.");
    }

    /**
     * The HTTP client refuses such a URL, so {@code tracer} and {@code init} fail and no Probe runs: nothing is
     * delivered to the application either.
     */
    @Test
    public void thePasswordOfAUrlIsNotInTheStartLine() throws Exception {
        EmbeddedFork.Run run = fork("password").request("expected", "spans,traces,metrics")
                .property("zorka.tracer.net.http.url", "http://user:secret@host/").run();

        run.assertValue("counted", "null");
        List<String> lines = linesWith(run, " started in ");
        assertEquals("start lines\n" + run.diag, 1, lines.size());
        assertFalse(run.diag, lines.get(0).contains("secret"));
        assertTrue(run.diag, lines.get(0).endsWith(" ms. Traces to: none. Metrics to: none."));
    }

    /** {@code metrics} and {@code init} fail here, but {@code tracer} runs, and Module Triggers create the others. */
    @Test
    public void aRefusedMetricsOutputLeavesTheExpectedOnesInTheStartLine() throws Exception {
        EmbeddedFork.Run run = fork("influxdb").request("expected", "spans,metrics")
                .property("zorka.influxdb", "true").property("zorka.influxdb.url", "http://user:secret@host/").run();

        assertStartLine(run, "Traces to: Micrometer Tracing. Metrics to: Micrometer.");
        assertFalse(run.diag, linesWith(run, " started in ").get(0).contains("secret"));
    }

    /** Only the second one has the Probe that counts here. */
    @Test
    public void metricsAreNamedWithoutTheMetricsModule() throws Exception {
        assertStartLine(fork("http").request("expected", "metrics").property("zorka.modules", "http").run(),
                "Traces to: none. Metrics to: Micrometer.");
        assertOutputs(fork("annotations").request("expected", "metrics").property("zorka.modules", "annotations").run(),
                "Traces to: none. Metrics to: Micrometer.");
    }

    /** A Module Trigger creates {@code tracer} later, with the first Probe that needs it. */
    @Test
    public void expectedOutputsAreNamedBeforeTheTracerModuleExists() throws Exception {
        EmbeddedFork.Run run = fork("jvm").request("expected", "spans,traces,metrics")
                .property("zorka.modules", "jvm").run();

        assertStartLine(run, "Traces to: Micrometer Tracing, Embedded zico. Metrics to: Micrometer.");
    }

    @Test
    public void aTracerThatIsOffHasNoExpectedOutputButMetricsStay() throws Exception {
        EmbeddedFork.Run run = fork("off").request("expected", "spans,traces,metrics")
                .property("zorka.tracer", "false").property("zorka.metrics", "false")
                .property("zorka.tracer.tuner.dir", "tuner").run();

        assertOutputs(run, "Traces to: none. Metrics to: Micrometer.");
    }

    @Test
    public void aTracerWithoutAnOutputIsReportedOnce() throws Exception {
        EmbeddedFork.Run run = fork("nothing").property("zorka.tracer", "true").run();

        assertOutputs(run, "Traces to: none. Metrics to: none.");
        assertEquals(run.diag, 1, linesWith(run, " WARN zorka zorka.tracer is true, but nothing receives traces. "
                + "Add Micrometer Tracing, zorka-spring-zico or zorka.tracer.net.http.url.").size());
        assertEquals("lines of Zorka\n" + run.diag, 2, run.zorkaLines().size());
    }

    @Test
    public void theStreamingTracerIsRefusedAndTheProbesCount() throws Exception {
        EmbeddedFork.Run run = fork("streaming").request("expected", "spans")
                .property("zorka.tracer.type", "streaming").run();

        assertOutputs(run, "Traces to: Micrometer Tracing. Metrics to: none.");
        assertEquals(run.diag, 1, linesWith(run, "streaming").size());
        assertTrue(run.diag, linesWith(run, "streaming").get(0).endsWith(" WARN zorka zorka.tracer.type=streaming is not "
                + "supported here, because zico does not support it yet. The setting is ignored."));
    }
}
