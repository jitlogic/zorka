/*
 * Copyright 2012-2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.spring.scheduling;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.SpanContexts;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Runs of synchronous {@code @Scheduled} methods through the transformed fake of {@code ScheduledMethodRunnable}. */
public class ScheduledRunUnitTest extends SchedulingTestBase {

    private int ran;

    private Runnable scheduled(String bean, Runnable body) {
        return (Runnable) call("scheduled", call(bean, body));
    }

    private void run(String bean) {
        int before = ran;
        scheduled(bean, () -> ran++).run();
        assertEquals("the method ran", before + 1, ran);
    }

    private void assertFails(RuntimeException expected, Runnable run) {
        try {
            run.run();
        } catch (RuntimeException e) {
            assertSame(expected, e);
            return;
        }
        fail("no exception");
    }

    @Test
    public void aRunIsARootSpanOfTheJob() {
        start();

        run("foo");

        TraceRecord span = onlySpan("job");
        assertJob("Foo.tick", span);
        assertFalse(error(span));
        assertNull("a Root Span", span.getParent());
    }

    @Test
    public void aRunOfACglibProxyIsNamedAfterTheBeanClass() {
        start();

        run("cglib");

        assertJob("Foo.tick", onlySpan("job"));
    }

    @Test
    public void aRunOfAJdkProxyIsNamedAfterTheInterfaceOfTheMethod() {
        start();

        run("proxy");

        assertJob("Ticker.tick", onlySpan("job"));
    }

    @Test
    public void aRunInsideASpanIsAChildOfIt() {
        start();

        traced(() -> {
            run("foo");
            return null;
        });

        TraceRecord span = onlySpan("job");
        assertJob("Foo.tick", span);
        assertSame(onlySpan("outer"), span.getParent());
    }

    @Test
    public void aRunInsideASpanJoinsItsDistributedTrace() {
        start("tracer.distributed", "yes");

        traced(() -> {
            run("foo");
            return null;
        });

        SpanContexts.assertChild(onlySpan("outer"), onlySpan("job"));
    }

    @Test
    public void aRunIsCountedAndSetsTheLastSuccess() {
        start();
        double before = System.currentTimeMillis() / 1000.0;

        run("foo");
        run("foo");

        assertEquals(2, succeeded("Foo.tick"), 0);
        assertEquals(before, scrape.value(LAST_SUCCESS, "job_system=\"spring.scheduling\"", name("Foo.tick")), 1);
    }

    @Test
    public void aFailedRunIsAnErrorAndNoSuccess() {
        start();
        RuntimeException e = new IllegalStateException("app");

        assertFails(e, scheduled("foo", () -> {
            throw e;
        }));

        assertTrue(error(onlySpan("job")));
        assertEquals(1, failed("Foo.tick", IllegalStateException.class), 0);
        assertEquals(0, succeeded("Foo.tick"), 0);
        assertTrue(samples(LAST_SUCCESS).toString(), samples(LAST_SUCCESS).isEmpty());
    }

    @Test
    public void aFailedRunLeavesTheLastSuccessAsItWas() throws Exception {
        start();
        run("foo");
        double last = scrape.value(LAST_SUCCESS, name("Foo.tick"));
        RuntimeException e = new IllegalStateException("app");
        Thread.sleep(20);

        assertFails(e, scheduled("foo", () -> {
            throw e;
        }));

        assertEquals(last, scrape.value(LAST_SUCCESS, name("Foo.tick")), 0);
    }

    @Test
    public void withoutTheTracerARunIsOnlyCounted() {
        start("tracer", "no");

        run("foo");

        assertTrue(spans("job").isEmpty());
        assertEquals(1, succeeded("Foo.tick"), 0);
        assertFalse(samples(LAST_SUCCESS).isEmpty());
    }

    @Test
    public void whileTheGroupIsOffNothingIsRegisteredOrDeclared() {
        start("jobs.instrument", "no");

        run("foo");

        for (String sdef : f.sdefs().keySet()) {
            assertFalse(sdef, sdef.startsWith("SCHEDULED_"));
        }
        assertTrue(spans("job").isEmpty());
        assertNoMetrics();
    }
}
