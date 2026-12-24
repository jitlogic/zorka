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
package com.jitlogic.zorka.instrument.spring.startup;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The {@code startup} Span of {@code SpringApplication.run}. */
public class SpringStartupUnitTest extends SpringStartupTestBase {

    @Test
    public void aRunIsOneStartupSpanWhateverTheMinimumTraceTime() {
        start();
        Object context = emptyContext();

        assertSame(context, run(application(() -> context)));

        TraceRecord span = onlySpan();
        assertEquals(0, span.getMarker().getMinimumTime());
        assertEquals("startup-test", attr(span, "local.service"));
    }

    @Test
    public void theStaticRunGivesOneSpanOfItsInstanceRun() {
        start();

        app.call(APP, "runStatic", app.call(APP, "mainClass"));

        assertEquals("DemoApplication", attr(onlySpan(), "service.name"));
    }

    @Test
    public void serviceNameIsTheApplicationName() {
        start();
        Object context = context(Collections.singletonMap("spring.application.name", "shop"));

        run(application(() -> context));

        assertEquals("shop", attr(onlySpan(), "service.name"));
    }

    @Test
    public void serviceNameIsTheMainClassWithoutAnApplicationName() {
        start();
        for (String name : new String[] {null, "", "  "}) {
            Object context = context(Collections.singletonMap("spring.application.name", name));
            run(application(() -> context));
        }

        List<TraceRecord> spans = spans();
        assertEquals(3, spans.size());
        for (TraceRecord span : spans) {
            assertEquals("DemoApplication", attr(span, "service.name"));
        }
    }

    @Test
    public void serviceNameIsAbsentWithoutAnApplicationNameAndAMainClass() {
        start();
        Object context = emptyContext();

        run(app.call(APP, "application", null, (Callable<Object>) () -> context));
        run(app.call(APP, "application", new Object() { }.getClass(),
            (Callable<Object>) () -> context));

        List<TraceRecord> spans = spans();
        assertEquals(2, spans.size());
        assertNull(attr(spans.get(0), "service.name"));
        assertNull(attr(spans.get(1), "service.name"));
    }

    @Test
    public void aNestedRunOnTheSameThreadIsNoSecondSpan() {
        start();
        Object outer = context(Collections.singletonMap("spring.application.name", "shop"));
        Object inner = context(Collections.singletonMap("spring.application.name", "bootstrap"));

        run(application(() -> {
            run(application(() -> inner));
            return outer;
        }));

        assertEquals("shop", attr(onlySpan(), "service.name"));
    }

    @Test
    public void twoRunsInSequenceAreTwoSpans() {
        start();
        Object context = emptyContext();

        run(application(() -> context));
        run(application(() -> context));

        assertEquals(2, spans().size());
    }

    private TraceRecord failingRun(RuntimeException failure) {
        try {
            run(application(() -> {
                throw failure;
            }));
            fail("no exception");
        } catch (RuntimeException e) {
            assertSame(failure, e);
        }
        return onlySpan();
    }

    @Test
    public void aFailedRunIsMarkedAsAnErrorAndNamedByItsMainClass() {
        start();

        TraceRecord span = failingRun(new IllegalStateException("broken bean"));

        assertTrue(error(span));
        assertEquals("DemoApplication", attr(span, "service.name"));
    }

    @Test
    public void anAbandonedRunGivesNoSpanAndTheNextRunItsOwn() {
        start();
        RuntimeException abandoned = (RuntimeException) app.call(APP, "abandoned");

        try {
            run(application(() -> {
                throw abandoned;
            }));
            fail("no exception");
        } catch (RuntimeException e) {
            assertSame(abandoned, e);
        }
        assertEquals(0, spans().size());

        Object context = emptyContext();
        run(application(() -> context));

        assertEquals(false, error(onlySpan()));
    }
}
