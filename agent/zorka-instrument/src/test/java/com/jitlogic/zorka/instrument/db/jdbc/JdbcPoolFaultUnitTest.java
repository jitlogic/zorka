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
package com.jitlogic.zorka.instrument.db.jdbc;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.test.support.LogCapture;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Faults in the Probes of group {@code jdbc.pool}: processors that throw or return null, and statistics that cannot be
 * read. Every constructor and borrow keeps its result or its very exception. {@code FaultInjectionUnitTest} runs the
 * chains on values of unexpected types.
 */
public class JdbcPoolFaultUnitTest extends JdbcPoolTestBase {

    private final AtomicInteger faults = new AtomicInteger();

    private final SpyProcessor throwing = rec -> {
        faults.incrementAndGet();
        throw new IllegalStateException("injected fault");
    };
    private final SpyProcessor returningNull = rec -> {
        faults.incrementAndGet();
        return null;
    };

    private final Connection connection = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
        new Class<?>[]{Connection.class}, (proxy, method, args) -> null);

    /** Registers every Probe of the group again, with each of its processors replaced by what {@code wrap} makes. */
    private void startWithProcessors(Function<SpyProcessor, SpyProcessor> wrap) {
        start();
        SpyLib spy = f.agent().getSpyLib();
        List<SpyDefinition> sdefs = new ArrayList<SpyDefinition>();
        for (SpyDefinition sdef : f.sdefs().values()) {
            if (sdef.getName().matches("(HIKARI|DBCP2|TOMCAT|UCP|VIBUR)_.*")) {
                sdefs.add(sdef);
            }
        }
        assertEquals(9, sdefs.size());
        for (SpyDefinition sdef : sdefs) {
            spy.add(sdef.mapProcessors(wrap));
        }
    }

    /** Makes a pool of each library, borrows from it, and has a borrow fail and one give up. */
    private void assertPoolsUnchanged() {
        List<Object> pools = new ArrayList<Object>();
        pools.add(create("hikari", "h", 1, 0, 0));
        pools.add(create("dbcp2", 1, 0, 0));
        pools.add(create("tomcat", "t", 1, 0, 0));
        pools.add(create("vibur", "v", true, 1, 0, 0));
        Object ucp = create("ucp", "u", 1, 0);
        pools.add(ucp);

        for (Object pool : pools) {
            assertNotNull(pool);
            scenario("handOut", pool, connection);
            assertSame(connection, borrow(pool));
        }
        for (Object pool : pools.subList(0, 4)) {
            exhausted(pool);
        }
        SQLException broken = new SQLException("broken");
        assertSame(broken, borrowFails(pools.get(0), broken));
        assertSame(broken, borrowFails(pools.get(1), broken).getCause());
        assertSame(broken, borrowFails(pools.get(2), broken));
        assertSame(broken, borrowFails(pools.get(3), broken));

        scenario("startPool", ucp);
        Object unreachable = create("ucp", "down", 0, 0);
        scenario("unreachable", unreachable);
        try {
            scenario("startPool", unreachable);
            fail("no exception");
        } catch (IllegalStateException e) {
            assertTrue(e.getCause() instanceof SQLException);
        }
    }

    @Test
    public void processorsThatThrowLeaveThePoolsUnchanged() {
        startWithProcessors(p -> throwing);
        assertPoolsUnchanged();
        cycle();
        assertTrue(faults.get() > 0);
    }

    @Test
    public void processorsThatReturnNullLeaveThePoolsUnchanged() {
        startWithProcessors(p -> returningNull);
        assertPoolsUnchanged();
        cycle();
        assertTrue(faults.get() > 0);
    }

    @Test
    public void processorsThatFailAfterTheirWorkLeaveThePoolsUnchanged() {
        startWithProcessors(p -> rec -> throwing.process(p.process(rec)));
        assertPoolsUnchanged();
        cycle();
        assertTrue(faults.get() > 0);
    }

    @Test
    public void thePoolsOwnProcessorsLeaveThePoolsUnchanged() {
        start();
        assertPoolsUnchanged();
        cycle();
        assertNoSpyErrors();
    }

    @Test
    public void statisticsThatCannotBeReadDoNotFailTheCollection() {
        start();
        Object broken = create("ucp", "broken", 0, 0);
        scenario("startPool", broken);
        scenario("breakStatistics", broken);
        create("ucp", "unstarted", 0, 0);
        try (LogCapture log = LogCapture.start()) {
            cycle();
            cycle();

            // an observer that throws is logged by the metrics API
            assertEquals(log.lines(ZorkaLogLevel.ERROR).toString(), 0, log.lines(ZorkaLogLevel.ERROR).size());
            assertTrue(log.lines(ZorkaLogLevel.WARN).toString(),
                log.lines(ZorkaLogLevel.WARN).stream().noneMatch(l -> l.contains("observer")));
        }
        assertEquals(0.0, waits("broken"), 0);
    }
}
