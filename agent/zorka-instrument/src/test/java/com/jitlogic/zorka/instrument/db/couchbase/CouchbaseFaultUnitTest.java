package com.jitlogic.zorka.instrument.db.couchbase;

import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Faults in the Probes: processors that throw or return null, and requests that throw. The SDK's calls stay as they are. */
public class CouchbaseFaultUnitTest extends CouchbaseTestBase {

    private final AtomicInteger faults = new AtomicInteger();

    /** Registers every Probe of the Module by its own matchers, with this processor alone in each stage. */
    private void startWith(SpyProcessor fault) {
        start("sql.params", "yes");
        List<SpyDefinition> own = new ArrayList<SpyDefinition>();
        for (SpyDefinition sdef : f.sdefs().values()) {
            if (sdef.getName().startsWith("CB_")) {
                own.add(sdef);
            }
        }
        assertEquals(4, own.size());
        stopAgent();

        start("couchbase.instrument", "no");
        SpyProcessor counted = rec -> {
            faults.incrementAndGet();
            return fault.process(rec);
        };
        SpyLib spy = f.agent().getSpyLib();
        for (SpyDefinition sdef : own) {
            spy.add(spy.instance(sdef.getName()).onEnter(counted).onReturn(counted).onError(counted)
                .include(sdef.getMatcherSet().getMatchers().toArray(new SpyMatcher[0])));
        }
    }

    private void assertCallsUnchanged() {
        Object get = call("kv", "get", "travel");
        exchange(get, "NOT_FOUND");
        assertEquals("NOT_FOUND", call("result", get));

        Object failing = call("kv", "get", "travel");
        Object error = call("failure");
        call("send", failing);
        call("fail", failing, error);
        assertSame(error, call("result", failing));

        Object cancelled = call("kv", "get", "travel");
        call("send", cancelled);
        call("cancel", cancelled, "TIMEOUT");
        assertEquals("cancelled: TIMEOUT", ((Throwable) call("result", cancelled)).getMessage());

        Object query = call("toExecute", call("query", "SELECT 1", null, null, Collections.singletonMap("id", 1), false));
        exchange(query, "SUCCESS");
        assertEquals("SUCCESS", call("result", query));

        RuntimeException application = new IllegalStateException("application");
        try {
            call("template", "findById", (Runnable) () -> {
                throw application;
            });
            fail("not thrown");
        } catch (IllegalStateException e) {
            assertSame(application, e);
        }
        assertTrue("faults " + faults, faults.get() >= 11);
    }

    @Test
    public void processorsThatThrowLeaveTheCallsUnchanged() {
        startWith(rec -> {
            throw new IllegalStateException("injected fault");
        });
        assertCallsUnchanged();
    }

    @Test
    public void processorsThatReturnNullLeaveTheCallsUnchanged() {
        startWith(rec -> null);
        assertCallsUnchanged();
    }

    @Test
    public void aRequestWhoseMembersThrowStillGivesOneSpan() {
        start();
        Object hostile = call("hostile");
        call("send", hostile);
        call("succeed", hostile, "SUCCESS");

        assertEquals(map("db.system.name", "couchbase", "db.operation.name", "get"), attrs(only()));
        assertEquals("SUCCESS", call("result", hostile));
        assertNoSpyErrors();
    }
}
