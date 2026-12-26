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
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.spy.SpyClassLookup;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.test.spy.support.TestSpyRetransformer;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.http.HttpModule;
import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * The outputs that the application expects and those that the settings turn on decide whether the Embedded Agent
 * traces: first the configuration made of a start request, then an Agent with that configuration.
 */
public class ExpectedOutputsUnitTest {

    private static final String NOTHING_RECEIVES = " is true, but nothing receives traces. "
            + "Add Micrometer Tracing, zorka-spring-zico or zorka.tracer.net.http.url.";

    private static final String STREAMING = "zorka.tracer.type=streaming is not supported here, "
            + "because zico does not support it yet. The setting is ignored.";

    /** Each output of traces alone: the expected outputs, then the settings. */
    private static final String[][] OUTPUTS = {
            {"spans"},
            {"traces"},
            {"", "zorka.tracer.net.http.url", "http://zico:8640"},
            {"", "zorka.tracer.net", "true"},
            {"", "zorka.tracer.zabbix", "true"},
            {"", "zorka.tracer.output.zipkin", "true"},
            {"", "zorka.tracer.tuner.dir", "/var/tuner"},
    };

    private AgentInstance agent;

    /** Shutdown hooks that the Agent asked the JVM for. */
    private final List<Thread> hooks = new ArrayList<Thread>();

    @After
    public void tearDown() {
        if (agent != null) {
            agent.shutdown();
        }
    }

    /** @param expected names of expected outputs with commas between them, null for none in the request */
    private static EmbeddedConfig from(String expected, String... properties) {
        Map<String, Object> request = new HashMap<String, Object>();
        request.put(EmbeddedAgent.PROPERTIES, ZorkaUtil.map((Object[]) properties));
        if (expected != null) {
            request.put(EmbeddedAgent.EXPECTED, new HashSet<String>(Arrays.asList(expected.split(","))));
        }
        return from(request);
    }

    private static EmbeddedConfig from(Map<String, Object> request) {
        return EmbeddedConfig.from(request, Collections.singletonMap("HOSTNAME", "box"), () -> "1@box");
    }

    private static String[] join(String[] a, int from, String... b) {
        String[] ret = Arrays.copyOfRange(a, from, a.length + b.length);
        System.arraycopy(b, 0, ret, a.length - from, b.length);
        return ret;
    }

    private static void assertTracer(boolean on, EmbeddedConfig embedded, String... messages) {
        assertEquals(on, embedded.config().boolCfg("tracer", !on));
        assertEquals(Arrays.asList(messages), embedded.messages());
    }

    @Test
    public void withoutAnOutputTheTracerIsOffAndOnlyTrueGivesAMessage() {
        for (String expected : new String[]{null, "", "metrics", "unknown"}) {
            assertTracer(false, from(expected));
            assertTracer(false, from(expected, "zorka.tracer", "true"), "zorka.tracer" + NOTHING_RECEIVES);
            assertTracer(false, from(expected, "zorka.tracer", "false"));
        }
    }

    @Test
    public void eachOutputAloneTurnsTheTracerOnUnlessItIsSwitchedOff() {
        for (String[] output : OUTPUTS) {
            assertTracer(true, from(output[0], join(output, 1)));
            assertTracer(true, from(output[0], join(output, 1, "zorka.tracer", "true")));
            assertTracer(false, from(output[0], join(output, 1, "zorka.tracer", "false")));
        }
    }

    @Test
    public void anotherProtocolOrFormatIsNoOutput() {
        assertTracer(false, from(null, "zorka.tracer.net", "true", "zorka.tracer.net.protocol", "zorka"));
        assertTracer(false, from(null, "zorka.tracer.output.zipkin", "true", "zorka.tracer.output.zipkin.format", "proto"));
    }

    @Test
    public void distributedTracingIsNoOutput() {
        assertTracer(false, from(null, "zorka.tracer.distributed", "true"));
    }

    @Test
    public void theMessageHasTheNameThatTheUserWrote() {
        Map<String, Object> request = new HashMap<String, Object>();
        request.put(EmbeddedAgent.ENVIRONMENT, Collections.singletonMap("ZORKA_TRACER", "true"));

        assertTracer(false, from(request), "ZORKA_TRACER" + NOTHING_RECEIVES);
    }

    @Test
    public void anUnreadableValueCountsAsNotSet() {
        long errors = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
        String message = "zorka.tracer has no valid value: maybe. Use true or false. The setting is ignored.";

        assertTracer(true, from("spans", "zorka.tracer", "maybe"), message);
        assertTracer(false, from(null, "zorka.tracer", "maybe"), message);
        assertEquals(errors + 2, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
    }

    @Test
    public void theTunerIsOffWithTheTracerUnlessItWasWritten() {
        assertFalse(from("spans", "zorka.tracer", "false", "zorka.tracer.tuner.dir", "/var/tuner").config()
                .boolCfg("tracer.tuner", true));
        assertTrue(from(null, "zorka.tracer", "false", "zorka.tracer.tuner", "true").config()
                .boolCfg("tracer.tuner", false));
        assertTrue(from("spans", "zorka.tracer.tuner.dir", "/var/tuner").config().boolCfg("tracer.tuner", false));
    }

    @Test
    public void theStreamingTracerIsRefusedWithOneMessageAndChangesNothingElse() {
        for (String[] output : OUTPUTS) {
            EmbeddedConfig embedded = from(output[0], join(output, 1, "zorka.tracer.type", "streaming"));
            assertTracer(true, embedded, STREAMING);
            assertNull(embedded.config().get("tracer.type"));
        }
        EmbeddedConfig none = from(null, "zorka.tracer.type", "streaming");
        assertTracer(false, none, STREAMING);
        assertNull(none.config().get("tracer.type"));
    }

    @Test
    public void noSettingIsAnExpectedOutput() {
        AgentConfig config = from(null, "zorka.expected", "spans,traces,metrics", "zorka.metrics", "true",
                "zorka.spans", "true", "zorka.traces", "true", "zorka.ownPaths", "/a").config();

        for (String output : new String[]{"metrics", "spans", "traces"}) {
            assertFalse(output, config.expects(output));
        }
        assertFalse(config.boolCfg("tracer", true));
    }

    @Test
    public void theOwnPathsOfTheRequestAreHandedOnButABrokenPattern() {
        Map<String, Object> request = new HashMap<String, Object>();
        request.put(EmbeddedAgent.OWN_PATHS, new LinkedHashSet<String>(Arrays.asList("/zico", "~/zico/(", "~/zico/.*")));

        EmbeddedConfig embedded = from(request);

        assertEquals(Arrays.asList("/zico", "~/zico/.*"), embedded.config().getOwnPaths());
        assertEquals(Collections.singletonList("The path pattern ~/zico/( of the application's own pages is not valid "
                + "and is ignored."), embedded.messages());
    }

    @Test
    public void theClassesOfEmbeddedZicoAreAFixedExclusion() {
        AgentConfig config = from(null, "zorka.tracerExclusions", "a.**", "zorka.ownPaths", "/a").config();

        assertEquals(Collections.singletonList("100:com.jitlogic.zico.**"), config.getTracerExclusions());
        assertEquals(Collections.emptyList(), config.getOwnPaths());
    }

    /** Starts an Agent without its loggers: they belong to the whole JVM. */
    private LTracer start(EmbeddedConfig embedded) {
        SpyClassLookup.INSTANCE = new SpyClassLookup();
        agent = new AgentInstance(embedded.config(), new TestSpyRetransformer(),
                Collections.singletonList(BuiltinModules.catalog())) {
            @Override
            protected void addShutdownHook(Thread hook) {
                hooks.add(hook);
            }

            @Override
            protected void removeShutdownHook(Thread hook) {
                hooks.remove(hook);
            }
        };
        agent.startModules();
        return (LTracer) agent.getTracer();
    }

    @Test
    public void anExpectedOutputAloneTurnsOnAsyncSpansAndTheFlushAtExit() {
        assertTrue(start(from("spans")).isAsyncEnabled());
        assertEquals(1, hooks.size());
        assertNull(agent.getTracerTuner());
    }

    @Test
    public void withoutAnOutputNeitherIsOnAlsoWhenTheTracerWasWritten() {
        assertFalse(start(from("metrics", "zorka.tracer", "true")).isAsyncEnabled());
        assertEquals(0, hooks.size());
    }

    @Test
    public void aTracerThatIsOffStartsNoTuner() {
        assertFalse(start(from("spans", "zorka.tracer", "false", "zorka.tracer.tuner.dir", "target/tuner"))
                .isAsyncEnabled());
        assertNull(agent.getTracerTuner());
        assertEquals(0, hooks.size());
    }

    @Test
    public void theLocalTracerRunsWhereTheStreamingOneWasWritten() {
        assertTrue(start(from("spans", "zorka.tracer.type", "streaming")).isAsyncEnabled());
    }

    @Test
    public void theLocalTracerRunsWithAnExternalZicoToo() {
        assertTrue(start(from(null, "zorka.tracer.type", "streaming",
                "zorka.tracer.net.http.url", "http://127.0.0.1:1")).isAsyncEnabled());
    }

    @Test
    public void theLocalTracerIsOffWithoutAnOutput() {
        assertFalse(start(from(null, "zorka.tracer.type", "streaming")).isAsyncEnabled());
    }

    @Test
    public void aBrokenOwnPathLeavesTheHttpProbesRunning() {
        Map<String, Object> request = new HashMap<String, Object>();
        request.put(EmbeddedAgent.PROPERTIES, Collections.singletonMap("zorka.modules", "http"));
        request.put(EmbeddedAgent.OWN_PATHS, Collections.singleton("~/zico/("));
        EmbeddedConfig embedded = from(request);

        start(embedded);

        assertEquals(1, embedded.messages().size());
        assertNotNull(agent.getModuleManager().registry().get(HttpModule.class));
        assertNotNull(agent.getClassTransformer().getSdef("SERVLET_HTTP"));
    }
}
