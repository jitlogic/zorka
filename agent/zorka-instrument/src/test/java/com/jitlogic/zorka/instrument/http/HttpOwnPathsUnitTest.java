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
package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.http.fake.FakeServlet;
import com.jitlogic.zorka.instrument.http.fake.FakeServletRequest;
import com.jitlogic.zorka.instrument.http.fake.FakeServletResponse;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

/** Requests to the own pages of an Embedded Agent's application leave no Span and no metric. */
public class HttpOwnPathsUnitTest extends HttpServerTestBase {

    @Override
    InstrumentFixture.Builder builder() {
        return super.builder().ownPaths("/zico", "~/zico/.*");
    }

    private double active() {
        taskScheduler.runCycle("*");
        return (Double) fixture.zabbix("http.server.active_requests.value");
    }

    /** One request from begin to end: seen by the Span and both metrics, or by none of them. */
    private void assertReported(boolean reported, String uri) {
        long calls = (Long) fixture.zabbix("http.server.calls[]");
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", new FakeServlet());
        rec.put("REQ", new FakeServletRequest(uri, "GET", null));
        rec.put("RESP", new FakeServletResponse(200));
        rec.put("T", 2000000L);
        rec.put("T1", 1000000L);
        rec.put("T2", 3000000L);

        fixture.run("SERVLET_HTTP", rec, SpyLib.ON_ENTER);
        assertEquals("active, " + uri, reported ? 1.0 : 0.0, active(), 0.0);
        if (reported) {
            assertNotNull("Span, " + uri, fixture.traceType());
        } else {
            assertNull("Span, " + uri, fixture.traceType());
        }
        fixture.run("SERVLET_HTTP", rec, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
        assertEquals("calls, " + uri, calls + (reported ? 1 : 0), fixture.zabbix("http.server.calls[]"));
        assertEquals("active after the end, " + uri, 0.0, active(), 0.0);
    }

    @Test
    public void withTheDefaultExclusions() {
        start();
        assertReported(false, "/zico");
        assertReported(false, "/zico/app.css");
        assertReported(false, "/favicon.ico");
        assertReported(true, "/zicorro");
        assertReported(true, "/orders");
    }

    @Test
    public void withExclusionsOfTheUser() {
        start("http.trace.exclude", "/health");
        assertReported(false, "/zico/app.css");
        assertReported(false, "/health");
        assertReported(true, "/favicon.ico");
    }

    @Test
    public void withAnIncludeOfTheUserThatMatchesThem() {
        start("http.trace.include", "~/zico.*");
        assertReported(false, "/zico/app.css");
        assertReported(true, "/zicorro");
    }
}
