/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.cbor.CborDataReader;
import com.jitlogic.zorka.common.cbor.TraceDataProcessor;
import com.jitlogic.zorka.common.cbor.TraceDataReader;
import com.jitlogic.zorka.common.http.HttpHandler;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.spy.output.HttpTraceTransport;
import com.jitlogic.zorka.core.spy.output.LTraceOutput;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static com.jitlogic.zorka.core.test.support.CoreTestUtil.invoke;
import static org.junit.Assert.*;

/** What zico receives for a Span and its Async Span: two trc POSTs of one trace id, the second a Span of its own. */
public class AsyncSpanOutputUnitTest extends AsyncSpanTestBase {

    private final List<HttpMessage> posts = Collections.synchronizedList(new ArrayList<HttpMessage>());

    @Before
    public void addHttpOutput() {
        HttpHandler capturing = new HttpHandler() {
            @Override
            public HttpMessage handle(HttpMessage message) {
                posts.add(message);
                return HttpMessage.RESP(200, "OK");
            }
        };
        tracer.output(new LTraceOutput(config, ZorkaUtil.map(
                "http.qlen", "0", "http.retries", "1", "http.retry.time", "1", "http.retry.exp", "1",
                "http.timeout", "1000"), symbols, new HttpTraceTransport(capturing)));
    }

    private List<HttpMessage> trcPosts() {
        List<HttpMessage> ret = new ArrayList<HttpMessage>();
        synchronized (posts) {
            for (HttpMessage m : posts) {
                if (m.getUri().endsWith("/submit/trc")) {
                    ret.add(m);
                }
            }
        }
        return ret;
    }

    private static class Recorder implements TraceDataProcessor {
        int starts, begins, ends;
        long spanId, parentId;

        public void stringRef(int symbolId, String symbol) { }
        public void methodRef(int symbolId, int classId, int methodId, int signatureId) { }
        public void traceStart(int pos, long tstart, int methodId) { starts++; }
        public void traceEnd(int pos, long tstop, long calls, int flags) { ends++; }
        public void traceBegin(long tstamp, int ttypeId, long spanId, long parentId) {
            begins++;
            this.spanId = spanId;
            this.parentId = parentId;
        }
        public void traceAttr(int attrId, Object attrVal) { }
        public void traceAttr(int ttypeId, int attrId, Object attrVal) { }
        public void exception(long excId, int classId, String message, long cause, List<int[]> stackTrace,
                              Map<Integer, Object> attrs) { }
        public void exceptionRef(long excId) { }
    }

    @Test
    public void spanAndItsAsyncSpanAreTwoPostsOfOneTraceIdAndTheSecondIsASpanOfItsOwn() throws Exception {
        Object key = new Object();

        invoke(fx, "inSpanKept", key, null);
        onThread("end", key, null);

        List<HttpMessage> trc = trcPosts();
        assertEquals(2, trc.size());
        DTraceContext pc = out.get(0).getMarker().getDstate(), sc = out.get(1).getMarker().getDstate();
        String traceId = ZorkaUtil.hex(pc.getTraceId1(), pc.getTraceId2());
        assertEquals(traceId, trc.get(0).getHeader("X-Zorka-Trace-ID"));
        assertEquals(traceId, trc.get(1).getHeader("X-Zorka-Trace-ID"));

        Recorder parent = new Recorder(), async = new Recorder();
        new TraceDataReader(new CborDataReader(trc.get(0).getBody()), parent).run();
        new TraceDataReader(new CborDataReader(trc.get(1).getBody()), async).run();

        assertEquals(pc.getSpanId(), parent.spanId);
        assertEquals(1, async.starts);
        assertEquals(1, async.begins);
        assertEquals(1, async.ends);
        assertEquals(sc.getSpanId(), async.spanId);
        assertEquals(pc.getSpanId(), async.parentId);
        assertNotEquals(0, async.spanId);
    }
}
