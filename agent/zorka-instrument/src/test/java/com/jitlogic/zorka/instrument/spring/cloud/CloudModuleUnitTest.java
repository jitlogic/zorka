package com.jitlogic.zorka.instrument.spring.cloud;

import com.example.feignapp.Answer;
import com.example.http.Wire;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.HttpDispatchFixture;
import feign.Client;
import feign.Request;
import feign.Response;
import org.junit.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.Assert.*;

/** Module {@code spring/cloud}: the switch of its Probe Group {@code cloud}. */
public class CloudModuleUnitTest {

    private static final String[] PROBES = {"FEIGN_CLIENT", "GATEWAY_WEBFLUX_ROUTE", "GATEWAY_MVC_ROUTE"};

    @Test
    public void withTheGroupOffTheWireClientHasTheSpan() throws IOException {
        try (HttpDispatchFixture f = HttpDispatchFixture.start(new String[]{"http", "spring/cloud"},
            "cloud.instrument", "no")) {
            for (String probe : PROBES) {
                assertFalse(probe, registered(f, probe));
            }
            Wire wire = (Wire) f.instantiate("com.example.http.WireClient", (Object) new int[]{200});
            Answer answer = () -> new Response(200);
            Client client = (Client) f.instantiate("com.example.feignapp.FixtureClient", wire, 2, null, answer);

            client.execute(new Request(Request.HttpMethod.GET, "http://svc:81/a", null), null);

            List<TraceRecord> spans = f.spans();
            assertEquals(spans.toString(), 2, spans.size());
        }
    }

    @Test
    public void theGroupIsOnByDefault() {
        try (HttpDispatchFixture f = HttpDispatchFixture.start(new String[]{"http", "spring/cloud"})) {
            for (String probe : PROBES) {
                assertTrue(probe, registered(f, probe));
            }
        }
    }

    private static boolean registered(HttpDispatchFixture f, String probe) {
        return f.fixture().sdefs().containsKey(probe);
    }
}
