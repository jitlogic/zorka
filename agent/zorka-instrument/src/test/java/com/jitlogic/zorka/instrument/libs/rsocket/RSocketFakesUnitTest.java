package com.jitlogic.zorka.instrument.libs.rsocket;

import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.Test;

import java.util.Arrays;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;

/** The fakes behave without the {@code libs/rsocket} Module. */
public class RSocketFakesUnitTest {

    @SuppressWarnings("unchecked")
    private static Map<String, Object> call(TransformingLoader loader, String scenario, Object... args) {
        return (Map<String, Object>) loader.call(RSocketFixture.APP, scenario, args);
    }

    @Test
    public void aSpringRequestResponseIsSentAndAnswered() throws Exception {
        try (InstrumentFixture f = InstrumentFixture.builder().tracer(true).start()) {
            TransformingLoader loader = new TransformingLoader(f.agent(), RSocketFixture.PREFIXES);
            assertNotSame(io.rsocket.Payload.class, loader.loadClass("io.rsocket.Payload"));

            Map<String, Object> r = call(loader, "request", "rr", "echo", "hello", null, "spring", "payload");

            assertEquals(Arrays.asList("REQUEST_RESPONSE 1 hello"), r.get("frames"));
            assertEquals(Arrays.asList("next echo hello", "complete"), r.get("signals"));
            assertEquals(Arrays.asList(0, 1), r.get("refCounts"));
        }
    }

    @Test
    public void aResponderAnswersARequestAndAStreamAndHandlesAFireAndForget() throws Exception {
        try (InstrumentFixture f = InstrumentFixture.builder().tracer(true).start()) {
            TransformingLoader loader = new TransformingLoader(f.agent(), RSocketFixture.PREFIXES);
            byte[] md = (byte[]) loader.call(RSocketFixture.APP, "composite", "echo", null);

            assertEquals(Arrays.asList("NEXT_COMPLETE 1 echo hi"),
                call(loader, "respond", "rr", md, "hi", "none", false).get("frames"));
            assertEquals(Arrays.asList("NEXT 1 item 0", "NEXT 1 item 1", "COMPLETE 1"),
                call(loader, "respond", "stream", md, "2", "none", false).get("frames"));
            assertEquals(Arrays.asList("ERROR 1"), call(loader, "respond", "rr", md, "fail", "none", false).get("frames"));
            assertEquals(Arrays.asList("log"), call(loader, "respond", "fnf", md, "log", "none", false).get("handled"));
            assertEquals(Arrays.asList("ticks"),
                call(loader, "respond", "stream", md, "ticks", "cancel", false).get("cancelled"));
        }
    }
}
