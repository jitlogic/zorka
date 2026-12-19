package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.core.spy.stracer.STracer;
import com.jitlogic.zorka.core.test.spy.support.MapCarrierAccess;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertTrue;

/** With the streaming tracer links do nothing, without an exception. */
public class SpanLinksStreamingUnitTest extends ZorkaFixture {

    public SpanLinksStreamingUnitTest() {
        configProperties.setProperty("tracer", "yes");
        configProperties.setProperty("tracer.type", "streaming");
    }

    @Test
    public void linkAndLinkFromDoNothing() {
        tracer.output(new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord obj) {
                return true;
            }
        });
        assertTrue(agentInstance.getTracer() instanceof STracer);
        Map<String, String> carrier = new HashMap<String, String>();
        carrier.put("traceparent", "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01");
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("C", carrier);

        tracer.link("0af7651916cd43dd8448eb211c80319c", "b7ad6b7169203331");
        tracer.linkFrom("C", new MapCarrierAccess()).process(rec);
    }
}
