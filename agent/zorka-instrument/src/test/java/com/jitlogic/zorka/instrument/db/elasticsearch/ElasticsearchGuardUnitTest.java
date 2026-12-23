package com.jitlogic.zorka.instrument.db.elasticsearch;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.db.elasticsearch.fake.Wire;
import com.jitlogic.zorka.instrument.http.HttpModule;
import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.*;

/**
 * The guard {@code http.client} of {@code ES_LL}, {@code ES_LL_ASYNC} and {@code ES_RETRY}: a Probe on the HC async
 * clients' {@code execute} that carries it too is inner beneath every form of call.
 */
public class ElasticsearchGuardUnitTest extends ElasticsearchTestBase {

    /** Threads on which the processors of the guarded {@code execute} ran. */
    private final List<String> ran = new CopyOnWriteArrayList<String>();

    @Before
    public void probeExecute() {
        start();
        Wire.answer.body = "answer";
        SpyLib spy = f.agent().getSpyLib();
        SpyProcessor note = rec -> {
            ran.add(Thread.currentThread().getName());
            return rec;
        };
        spy.add(spy.instrument("HC_EXECUTE")
            .guard(HttpModule.CLIENT_GUARD)
            .onEnter(note)
            .include(spy.byMethod("org.apache.http.impl.nio.client.CloseableHttpAsyncClient", "execute"),
                spy.byMethod("org.apache.hc.client5.http.impl.async.CloseableHttpAsyncClient", "execute")));
    }

    private void apache() {
        for (String client : new String[] {"8x", "9x"}) {
            call("apache", client, "GET", "/other");
        }
    }

    @Test
    public void theGuardedExecuteRunsOutsideAnElasticsearchClient() {
        apache();
        assertEquals(2, ran.size());
    }

    @Test
    public void theGuardedExecuteBeneathEveryFormAndRetryIsInner() {
        Runnable done = () -> {
        };
        for (String client : CLIENTS) {
            call("sync", client, "es/search", "POST", "/idx/_search");
            Wire.answer.retries = 2;
            call("async", client, "es/search", "POST", "/idx/_search");
            Wire.complete();
            call("template", client, "save");
        }
        for (String client : new String[] {"8x", "9x"}) {
            call("raw", client, "GET", "/idx/_doc/1");
            Wire.answer.retries = 1;
            call("retryingSync", client, "es/search", "POST", "/idx/_search");
            Wire.answer.retries = 1;
            call("rawAsync", client, "GET", "/idx/_doc/1", done);
            Wire.complete();
        }
        synchronized (Wire.SENT) {
            assertEquals(3 * (1 + 3 + 1) + 2 * (1 + 2 + 2), Wire.SENT.size());
        }
        assertEquals("processors of the guarded execute ran", "[]", ran.toString());

        apache();
        assertEquals("the guard is let go after every call", 2, ran.size());
        assertNoSpyErrors();
    }
}
