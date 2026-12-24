package com.jitlogic.zorka.instrument.db.infinispan;

import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;

/**
 * {@code ISPN_BEGIN_14} and {@code ISPN_DONE_14}: the operation of Hot Rod 14.0 to 15.0 is the future itself, built on
 * the calling thread and completed on the response thread.
 */
public class InfinispanAsync14UnitTest extends InfinispanAsyncCases {

    @Test
    public void anOperationSentAgainBeginsNothingMore() {
        Map<String, Object> r = async("getAsync", options("retry", true));

        assertEquals(2, r.get("requests"));
        assertEquals(describe(out), 1, spans().size());
        assertEquals(1L, zabbix("db.client.calls[]"));
    }
}
