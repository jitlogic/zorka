package com.jitlogic.zorka.instrument.db.elasticsearch;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.plugins.TimeDiffProcessor;
import com.jitlogic.zorka.instrument.db.elasticsearch.fake.Wire;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/**
 * Every processor of every Probe of the Module in turn throws, returns null or finds values of unexpected types; every
 * faked call keeps its result or its exception. (Faulty values in the chains as they are: FaultInjectionUnitTest.)
 */
public class ElasticsearchFaultUnitTest extends ElasticsearchTestBase {

    /** The record fields that hold the application's objects. */
    private static final String[] APPLICATION_FIELDS = {"REQ", "ENDPOINT", "RET", "ERR", "LISTENER", "OUTCOME",
        "METHOD"};

    private static final String[] SDEFS = {"ES_OP", "ES_OP_ASYNC", "ES_LL", "ES_LL_ASYNC", "ES_LL_DONE",
        "ES_RETRY", "ES_SPRING_DATA"};

    private final AtomicInteger faults = new AtomicInteger();
    /** Calls after which the caller's or the I/O thread kept state of the Probes. */
    private final List<String> left = Collections.synchronizedList(new ArrayList<String>());

    private SpyProcessor faulty(final String fault, final SpyProcessor real) {
        return rec -> {
            faults.incrementAndGet();
            if ("throw".equals(fault)) {
                throw new IllegalStateException("injected fault");
            }
            if ("null".equals(fault)) {
                return null;
            }
            for (String field : APPLICATION_FIELDS) {
                if (rec.containsKey(field)) {
                    rec.put(field, 17);
                }
            }
            return real.process(rec);
        };
    }

    private void complete(String method) {
        Wire.complete(() -> {
            if (covered() || slot() != null) {
                left.add(method + " on the I/O thread");
            }
        });
    }

    /** {@link #calls} on a thread of its own: state a faulty processor leaves behind goes with it. */
    private List<String> callsOnNewThread() throws Exception {
        ExecutorService thread = Executors.newSingleThreadExecutor();
        try {
            return thread.submit(this::calls).get();
        } finally {
            thread.shutdown();
        }
    }

    private String outcome(String method, Object... args) {
        Throwable e = null;
        Object result = null;
        try {
            result = call(method, args);
            if (result instanceof CompletableFuture) {
                complete(method);
                result = ((CompletableFuture<?>) result).get();
            } else {
                complete(method);
            }
        } catch (ExecutionException x) {
            e = x.getCause();
        } catch (IllegalStateException x) {
            e = x.getCause() != null ? x.getCause() : x;
        } catch (Exception x) {
            e = x;
        }
        if (covered() || slot() != null) {
            left.add(method + " on the caller's thread");
        }
        return method + " " + (e != null ? e.getClass().getName() : String.valueOf(result));
    }

    /** One run of every form of call, its errors included. */
    private List<String> calls() {
        List<String> ret = new ArrayList<String>();
        final AtomicInteger done = new AtomicInteger();
        for (String client : new String[] {"8x", "9x"}) {
            Wire.reset();
            Wire.answer.body = "answer";
            ret.add(outcome("sync", client, "es/search", "POST", "/idx/_search"));
            ret.add(outcome("raw", client, "GET", "/idx/_doc/1"));
            ret.add(outcome("async", client, "es/search", "POST", "/idx/_search"));
            Wire.answer.retries = 1;
            ret.add(outcome("rawAsync", client, "GET", "/idx/_doc/1", (Runnable) done::incrementAndGet));
            ret.add(outcome("template", client, "save"));

            Wire.answer.status = 404;
            Wire.answer.esError = true;
            ret.add(outcome("sync", client, "es/get", "GET", "/idx/_doc/1"));
            ret.add(outcome("async", client, "es/get", "GET", "/idx/_doc/1"));
            Wire.answer.responseException = true;
            ret.add(outcome("raw", client, "GET", "/idx/_doc/1"));

            Wire.answer.failure = new IOException("refused");
            ret.add(outcome("sync", client, "es/search", "POST", "/idx/_search"));
            ret.add(outcome("async", client, "es/search", "POST", "/idx/_search"));
        }
        ret.add("listeners " + done.get());
        return ret;
    }

    /**
     * The ON_SUBMIT processors up to the Probe's first one, which clears the thread's state (the framework's timer runs
     * before it): the state stays when one of them fails.
     */
    private static List<SpyProcessor> clearing(SpyDefinition sdef) {
        List<SpyProcessor> ret = new ArrayList<SpyProcessor>();
        for (SpyProcessor p : sdef.getProcessors(SpyLib.ON_SUBMIT)) {
            ret.add(p);
            if (!(p instanceof TimeDiffProcessor)) {
                break;
            }
        }
        return ret;
    }

    @Test
    public void everyFaultyProcessorLeavesTheCallsUnchanged() throws Exception {
        start();
        List<String> expected = callsOnNewThread();
        assertEquals(left.toString(), 0, left.size());
        assertEquals(expected.toString(), "sync answer", expected.get(0));
        assertTrue(expected.toString(),
            expected.contains("sync co.elastic.clients.elasticsearch._types.ElasticsearchException"));

        SpyLib spy = f.agent().getSpyLib();
        int exercised = 0;
        for (String name : SDEFS) {
            SpyDefinition sdef = (SpyDefinition) f.sdefs().get(name);
            assertNotNull(name, sdef);
            List<SpyProcessor> processors = new ArrayList<SpyProcessor>();
            for (int stage = SpyLib.ON_ENTER; stage <= SpyLib.ON_SUBMIT; stage++) {
                processors.addAll(sdef.getProcessors(stage));
            }
            List<SpyProcessor> clearing = clearing(sdef);
            for (int i = 0; i < processors.size(); i++) {
                for (String fault : new String[] {"throw", "null", "types"}) {
                    final SpyProcessor target = processors.get(i);
                    spy.add(sdef.mapProcessors(p -> p == target ? faulty(fault, p) : p));
                    faults.set(0);
                    left.clear();
                    String what = name + " processor " + i + " " + fault;
                    assertEquals(what, expected, callsOnNewThread());
                    assertTrue(what + " never ran", faults.get() > 0);
                    if (!clearing.contains(target)) {
                        assertEquals(what + " " + left, 0, left.size());
                    }
                }
                exercised++;
            }
            spy.add(sdef);
        }
        assertTrue("processors exercised: " + exercised, exercised > 20);
    }
}
