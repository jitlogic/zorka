package com.jitlogic.zorka.instrument.db.neo4j;

import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

/**
 * Faults in the Probes: processors that throw or return null, and a query whose members throw. The calls of the driver
 * and of the template stay as they are. {@code FaultInjectionUnitTest} covers unexpected types.
 */
public class Neo4jFaultUnitTest extends Neo4jTestBase {

    private static final String MATCH = "MATCH (n) RETURN n";

    private static final Set<String> PROBES = new TreeSet<String>(Arrays.asList("NEO4J_RUN", "NEO4J_SLOT_A",
        "NEO4J_HANDLER_A", "NEO4J_HANDLER_B", "NEO4J_DONE", "NEO4J_SPRING_DATA"));

    /** The Probes whose processor ran. */
    private final Set<String> faulted = Collections.synchronizedSet(new TreeSet<String>());

    /** Registers every Probe of the Module by its own matchers, with this processor alone in each stage. */
    private void startWith(SpyProcessor fault) {
        start("sql.params", "yes");
        List<SpyDefinition> own = new ArrayList<SpyDefinition>();
        for (SpyDefinition sdef : f.sdefs().values()) {
            if (sdef.getName().startsWith("NEO4J_")) {
                own.add(sdef);
            }
        }
        assertEquals(PROBES.size(), own.size());
        stopAgent();

        start("neo4j.instrument", "no");
        SpyLib spy = f.agent().getSpyLib();
        for (SpyDefinition sdef : own) {
            SpyProcessor counted = rec -> {
                faulted.add(sdef.getName());
                return fault.process(rec);
            };
            spy.add(spy.instance(sdef.getName()).onEnter(counted).onReturn(counted).onError(counted)
                .include(sdef.getMatcherSet().getMatchers().toArray(new SpyMatcher[0])));
        }
    }

    /** The scenarios check that a run that throws gives the application the very exception. */
    private void assertCallsUnchanged() {
        for (String api : new String[] {"auto", "rx", "tx", "tx-rx", "a-auto", "a-tx"}) {
            run(api, false, MATCH, "success");
            run(api, true, MATCH, "error");
        }
        call("failingRun", "auto", MATCH);
        call("routing", MATCH);
        call("template", "save", false);
        try {
            call("template", "save", true);
            fail("not thrown");
        } catch (IllegalStateException e) {
            assertEquals("application", e.getMessage());
        }
        assertEquals(PROBES, faulted);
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
    public void aQueryWhoseMembersThrowStillGivesOneSpan() {
        start("sql.params", "yes");

        for (String api : new String[] {"auto", "rx", "tx", "tx-rx"}) {
            call("hostileRun", api);

            TraceRecord span = only();
            assertNull(api, attr(span, "db.query.text"));
            assertEquals(api, "other", attr(span, "db.operation.name"));
            assertEquals(api, "neo-1", attr(span, "server.address"));
            out.clear();
        }
        assertEquals(1, series().size());
    }
}
