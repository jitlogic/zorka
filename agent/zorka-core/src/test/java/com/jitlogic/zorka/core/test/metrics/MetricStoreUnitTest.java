/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.core.test.metrics;

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.ext.Extension;
import com.jitlogic.zorka.core.ext.ExtensionManager;
import com.jitlogic.zorka.core.metrics.MetricDefinition;
import com.jitlogic.zorka.core.metrics.MetricKind;
import com.jitlogic.zorka.core.metrics.MetricListener;
import com.jitlogic.zorka.core.metrics.MetricStore;
import com.jitlogic.zorka.core.metrics.StoredMetric;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/** Declaration, sharing, release, listeners and observers of the {@link MetricStore}. */
public class MetricStoreUnitTest {

    private final MetricStore store = new MetricStore(() -> 1000);

    @Before
    public void clearCounters() {
        AgentDiagnostics.clear(AgentDiagnostics.CONFIG_ERRORS);
    }

    private static MetricDefinition call(String name, String unit, String family, String... labels) {
        return new MetricDefinition(MetricKind.CALL, name, unit, family, labels);
    }

    @Test
    public void testDeclaredMetricIsInTheStoreWithItsDefinition() {
        StoredMetric m = store.declare(call("a.duration", "s", "fam", "x", "y"), null);

        assertNotNull(m);
        assertSame(m, store.find("a.duration"));
        assertEquals(1, store.metrics().size());
        assertEquals(MetricKind.CALL, m.definition().kind());
        assertEquals("s", m.definition().unit());
        assertEquals("fam", m.definition().zabbixFamily());
        assertArrayEquals(new String[]{"x", "y"}, m.definition().labelAttrs());
        assertTrue(m.familyAccepted());
        assertNull(m.owner());
        assertTrue(m instanceof CallMetric);
    }

    @Test
    public void testEqualRedeclarationSharesMetricUntilTheLastRelease() {
        StoredMetric a = store.declare(call("a.duration", "s", "fam", "x"), null);
        StoredMetric b = store.declare(call("a.duration", "s", "fam", "x"), null);

        assertSame(a, b);
        store.release(a);
        assertSame(a, store.find("a.duration"));
        store.release(b);
        assertNull(store.find("a.duration"));
        assertTrue(store.metrics().isEmpty());
        assertEquals(0, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
    }

    @Test
    public void testMismatchingRedeclarationIsAConfigurationErrorAndYieldsNothing() {
        StoredMetric a = store.declare(call("a.duration", "s", null, "x"), null);

        assertNull(store.declare(call("a.duration", "ms", null, "x"), null));
        assertNull(store.declare(new MetricDefinition(MetricKind.COUNTER, "a.duration", "s", null, "x"), null));

        assertEquals(2, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
        assertSame(a, store.find("a.duration"));
        store.release(a); // a mismatching declaration holds no reference
        assertNull(store.find("a.duration"));
    }

    @Test
    public void testLabelOrderBelongsToTheDefinition() {
        store.declare(call("a.duration", "s", null, "x", "y"), null);

        assertNull(store.declare(call("a.duration", "s", null, "y", "x"), null));
        assertEquals(1, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
    }

    @Test
    public void testFamilyUsedByAnotherNameIsRefusedForKeysOnly() {
        StoredMetric a = store.declare(call("a.duration", "s", "fam", "x"), null);
        StoredMetric b = store.declare(call("b.duration", "s", "fam", "x"), null);

        assertNotNull(b);
        assertEquals(1, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
        assertTrue(a.familyAccepted());
        assertFalse(b.familyAccepted());

        store.release(a); // frees the family; a new declaration may take it
        StoredMetric c = store.declare(call("c.duration", "s", "fam", "x"), null);
        assertTrue(c.familyAccepted());
        assertEquals(1, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
    }

    @Test
    public void testListenersHearOfAMetricOnceWhenAddedAndOnceWhenRemoved() {
        final List<String> events = new ArrayList<String>();
        store.addListener(new MetricListener() {
            @Override
            public void metricAdded(StoredMetric m) {
                events.add("+" + m.definition().otelName());
            }

            @Override
            public void metricRemoved(StoredMetric m) {
                events.add("-" + m.definition().otelName());
            }
        });

        StoredMetric a = store.declare(call("a.duration", "s", null), null);
        StoredMetric b = store.declare(call("a.duration", "s", null), null);
        assertEquals(1, events.size());
        store.release(a);
        assertEquals(1, events.size());
        store.release(b);

        assertEquals(java.util.Arrays.asList("+a.duration", "-a.duration"), events);
    }

    @Test
    public void testObserversRunInOrderAndAThrowingOneIsLoggedOnce() {
        final List<String> ran = new ArrayList<String>();
        store.onCollect(new Runnable() {
            public void run() {
                ran.add("first");
                throw new IllegalStateException("boom");
            }
        });
        store.onCollect(new Runnable() {
            public void run() {
                ran.add("second");
            }
        });

        try (MetricLogCapture log = new MetricLogCapture()) {
            store.runObservers();
            store.runObservers();

            assertEquals(java.util.Arrays.asList("first", "second", "first", "second"), ran);
            assertEquals(1, log.lines(ZorkaLogLevel.WARN, "boom").size());
        }
    }

    /** {@code getMessage} throws, so {@code toString} does too: the exception cannot be printed. */
    private static class Hostile extends RuntimeException {
        @Override
        public String getMessage() {
            throw new IllegalStateException("hostile");
        }
    }

    @Test
    public void testObserversRunOnAfterOneThrowsAnExceptionThatCannotBePrinted() {
        final AtomicInteger runs = new AtomicInteger();
        store.onCollect(new Runnable() {
            public void run() {
                throw new Hostile();
            }
        });
        store.onCollect(new Runnable() {
            public void run() {
                runs.incrementAndGet();
            }
        });

        try (MetricLogCapture log = new MetricLogCapture()) {
            store.runObservers();
            store.runObservers();

            assertEquals(2, runs.get());
            assertEquals(1, log.lines(ZorkaLogLevel.WARN, Hostile.class.getName()).size());
        }
    }

    @Test
    public void testRemovedObserverDoesNotRun() {
        final AtomicInteger runs = new AtomicInteger();
        MetricStore.Registration registration = store.onCollect(new Runnable() {
            public void run() {
                runs.incrementAndGet();
            }
        });
        store.runObservers();
        registration.close();
        store.runObservers();

        assertEquals(1, runs.get());
    }

    @Test
    public void testExtensionOwnsTheMetricAndCountsItsConfigurationErrors() {
        Properties props = ZorkaConfig.defaultProperties(AgentConfig.DEFAULT_CONF_PATH);
        props.setProperty("zorka.home.dir", System.getProperty("java.io.tmpdir"));
        ExtensionManager manager = new ExtensionManager(new AgentConfig(props));
        Extension ext = manager.attach("owner", "0.1", ModuleCatalog.of());
        Extension other = manager.attach("other", "0.1", ModuleCatalog.of());

        StoredMetric a = store.declare(call("a.duration", "s", "fam", "x"), ext);
        assertSame(ext, a.owner());
        assertSame(a, store.declare(call("a.duration", "s", "fam", "x"), other));
        assertSame("the first declarer owns a shared metric", ext, a.owner());
        assertEquals(0, ext.configErrors());

        assertNull(store.declare(call("a.duration", "ms", "fam", "x"), other)); // mismatch: the declarer's error
        assertEquals(1, other.configErrors());
        assertEquals(0, ext.configErrors());

        store.declare(call("b.duration", "s", "fam", "x"), ext); // family reuse: the declarer's error
        assertEquals(1, ext.configErrors());
        assertEquals(1, other.configErrors());
        assertEquals(2, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
    }
}
