package com.jitlogic.zorka.instrument.db.mybatis;

import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import org.junit.Test;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

/** The {@code Executor} Probe over instrumented fakes, with real dispatch, JDBC Spans and metrics. */
public class MybatisExecutorUnitTest extends MybatisTestBase {

    private static final String FIND = "com.example.PersonMapper.findById";
    private static final String COUNT = "com.example.PersonMapper.countAll";

    private final List<Integer> depths = new ArrayList<Integer>();

    /** One JDBC execution inside the executor; notes the open frames. */
    private Callable<Object> execution(Object result) {
        return () -> {
            depths.add(frames());
            jdbc();
            return result;
        };
    }

    private void assertOneFrameAndOneRecord(String kind, String method, Object result) {
        start();
        Object executor = executor(kind, execution(result));

        Object returned = mybatis("call", executor, method, statement(FIND));
        if (result instanceof Integer) {
            assertEquals(result, returned);
        } else {
            assertSame(result, returned);
        }
        jdbc();

        assertEquals(Collections.singletonList(1), depths);
        assertEquals(0, frames());
        assertEquals(describe(), Arrays.<Object>asList(FIND, null), statementIds());
        assertEquals(1.0, value(DURATION, id(FIND)), 0);
        assertEquals(0.0, value(DURATION, id(FIND), "error_type"), 0);
        assertNoSpyErrors();
    }

    @Test
    public void updateOnABareExecutor() {
        assertOneFrameAndOneRecord("base", "update", Integer.valueOf(1000));
    }

    @Test
    public void updateThroughTheCachingExecutor() {
        assertOneFrameAndOneRecord("cached", "update", Integer.valueOf(1000));
    }

    @Test
    public void updateThroughAPluginProxy() {
        assertOneFrameAndOneRecord("proxied", "update", Integer.valueOf(1000));
    }

    @Test
    public void queryOnABareExecutor() {
        assertOneFrameAndOneRecord("base", "query", new ArrayList<Object>());
    }

    @Test
    public void queryThroughTheCachingExecutor() {
        assertOneFrameAndOneRecord("cached", "query", new ArrayList<Object>());
    }

    @Test
    public void queryThroughAPluginProxy() {
        assertOneFrameAndOneRecord("proxied", "query", new ArrayList<Object>());
    }

    @Test
    public void queryCursorThroughTheCachingExecutor() {
        assertOneFrameAndOneRecord("cached", "queryCursor", null);
    }

    @Test
    public void aCallServedFromTheCacheIsCounted() {
        start();
        Object executor = executor("hit", execution(null));

        mybatis("call", executor, "query", statement(FIND));

        assertEquals(describe(), 0, out.size());
        assertEquals(1.0, value(DURATION, id(FIND)), 0);
        assertEquals(0, frames());
    }

    @Test
    public void aDriverExceptionIsRecordedAndReachesTheCaller() {
        start();
        SQLException failure = new SQLException("duplicate");
        scenario("connection", source);
        scenario("fail", source, failure);
        // the driver's own exception passes the executor, not wrapped by the test's loader
        Object executor = executor("proxied", () -> {
            try {
                return jdbc();
            } catch (IllegalStateException e) {
                throw (SQLException) e.getCause();
            }
        });

        try {
            mybatis("call", executor, "update", statement(FIND));
            fail("no exception");
        } catch (IllegalStateException e) {
            assertSame(failure, e.getCause());
        }

        assertEquals(0, frames());
        assertEquals(describe(), Arrays.<Object>asList(FIND), statementIds());
        assertEquals(1.0, value(DURATION, id(FIND), "error_type=\"java.sql.SQLException\""), 0);
        assertNoSpyErrors();
    }

    @Test
    public void aRuntimeExceptionClosesTheFrame() {
        start();
        RuntimeException failure = new IllegalArgumentException("mapping");
        for (String method : new String[]{"update", "query", "queryCursor"}) {
            Object executor = executor("cached", () -> {
                throw failure;
            });
            try {
                mybatis("call", executor, method, statement(FIND));
                fail("no exception");
            } catch (RuntimeException e) {
                assertSame(failure, e);
            }
            assertEquals(0, frames());
        }
        jdbc();

        assertEquals(describe(), Arrays.<Object>asList((Object) null), statementIds());
        assertEquals(3.0, value(DURATION, id(FIND), "error_type=\"java.lang.IllegalArgumentException\""), 0);
    }

    @Test
    public void aStatementRunInsideAnotherOneBelongsToTheOuterOne() {
        start();
        Object nested = executor("base", execution(1));
        Object executor = executor("base", () -> {
            mybatis("call", nested, "update", statement(COUNT));
            jdbc();
            return 1;
        });

        mybatis("call", executor, "update", statement(FIND));

        assertEquals(Collections.singletonList(1), depths);
        assertEquals(describe(), Arrays.<Object>asList(FIND, FIND), statementIds());
        assertEquals(1.0, value(DURATION, id(FIND)), 0);
        assertEquals(0.0, value(DURATION, id(COUNT)), 0);
    }

    @Test
    public void aStatementWithoutAReadableIdIsCountedWithoutTheLabel() {
        start();
        Object executor = executor("cached", execution(1));

        assertEquals(1, mybatis("call", executor, "update",
            mybatis("brokenStatement", new IllegalStateException("getId"))));
        assertEquals(1, mybatis("call", executor, "update", statement(null)));

        assertEquals(describe(), Arrays.<Object>asList(null, null), statementIds());
        List<String> samples = GaugeScrape.containing(collected(), DURATION);
        samples.removeIf(line -> line.startsWith("#"));
        assertEquals(samples.toString(), 1, samples.size());
        assertEquals(samples.toString(), 0, GaugeScrape.containing(samples, "mybatis_statement_id").size());
        assertEquals(samples.toString(), true, samples.get(0).endsWith(" 2") || samples.get(0).endsWith(" 2.0"));
        assertEquals(0, frames());
        assertNoSpyErrors();
    }

    @Test
    public void withTheGroupOffThereIsNoProbeAndNoSeries() {
        start("mybatis.instrument", "no");
        Object executor = executor("cached", execution(1));

        mybatis("call", executor, "update", statement(FIND));

        assertEquals(Collections.emptyList(), probes());
        assertEquals(describe(), Arrays.<Object>asList((Object) null), statementIds());
        assertEquals(Collections.emptyList(), GaugeScrape.containing(collected(), "mybatis"));
    }

    @Test
    public void withTheTracerOffTheMetricStillCounts() {
        startWithoutTracing();
        Object executor = executor("cached", execution(1));

        assertEquals(1, mybatis("call", executor, "update", statement(FIND)));

        assertEquals(1.0, value(DURATION, id(FIND)), 0);
        assertEquals(0, frames());
        assertNoSpyErrors();
    }
}
