/*
 * Copyright 2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.jitlogic.zorka.embedded;

import com.jitlogic.zorka.core.metrics.MetricCollector;
import com.jitlogic.zorka.core.metrics.MetricRow;
import com.jitlogic.zorka.core.metrics.MetricRowSource;
import com.jitlogic.zorka.core.metrics.MetricStore;
import com.jitlogic.zorka.core.metrics.MetricSubscriptions;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Function;

import static org.junit.Assert.*;

/** The service {@code metrics}, and what is common to all services of the Agent, as the application sees them. */
public class BridgeMetricsUnitTest {

    @Rule
    public final BridgeFixture bridge = new BridgeFixture();

    /** Has one new row for each call. */
    private final MetricRowSource source = () -> {
        long[] id = {0};
        return () -> Collections.singletonList(new Object[] {MetricRow.ADD, ++id[0]});
    };

    private final MetricSubscriptions subscriptions = new MetricSubscriptions(source);

    /** Nothing is scheduled: the test runs the cycles. */
    private final MetricCollector collector = new MetricCollector(new MetricStore(() -> 2), 7, () -> 10000, () -> 10000,
            "metrics.interval", subscriptions);

    @Before
    public void open() {
        bridge.registry.offer(Bridge.METRICS, subscriptions::subscribe);
        Bridge.open(bridge.registry);
    }

    private static List<?> received(BiFunction<String, Object, Object> app) {
        return (List<?>) app.apply("received", null);
    }

    @Test
    public void theApplicationSubscribesWithTypesOfTheJdkOnly() throws Exception {
        BiFunction<String, Object, Object> app = BridgeFixture.newAppSide();

        Runnable end = (Runnable) app.apply("subscribe", Bridge.METRICS);
        assertEquals(1, received(app).size());
        collector.run();
        assertEquals(2, received(app).size());
        Object[] row = (Object[]) ((List<?>) received(app).get(1)).get(0);
        assertEquals(Bridge.METRIC_ADD, row[Bridge.METRIC_OPERATION]);
        assertEquals(2L, row[Bridge.METRIC_ID]);

        end.run();
        collector.run();
        assertEquals(2, received(app).size());
    }

    @Test
    public void aServiceIsAlwaysTheSameObject() {
        assertNotNull(Bridge.find(Bridge.METRICS));
        assertSame(Bridge.find(Bridge.METRICS), Bridge.find(Bridge.METRICS));
    }

    @Test
    public void aFailureInsideAServiceIsNullForTheApplication() throws Exception {
        class Hostile extends RuntimeException {
            @Override
            public String getMessage() {
                throw new IllegalStateException("message");
            }
        }
        Function<Object, Object> broken = argument -> {
            throw new Hostile();
        };
        bridge.registry.offer("broken", broken);
        BiFunction<String, Object, Object> app = BridgeFixture.newAppSide();

        assertNull(app.apply("subscribe", "broken"));
        assertNull(app.apply("subscribe", "broken"));

        assertEquals(2, bridge.errors());
        assertEquals("once for the life of the JVM", 1, bridge.lines(ZorkaLogLevel.WARN).size());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void anArgumentOfAWrongTypeIsAFailureInsideTheService() {
        Function<Object, Object> metrics = (Function<Object, Object>) Bridge.find(Bridge.METRICS);

        assertNull(metrics.apply("no consumer"));
        assertNull(metrics.apply(null));

        assertEquals(2, bridge.errors());
    }

    /** What the application gets for a subscription; made in a method of its own, whose variables do not hold the loader. */
    private static final class Subscribed {
        final Runnable end;
        final WeakReference<ClassLoader> loader;

        Subscribed(boolean failing) throws Exception {
            BiFunction<String, Object, Object> app = BridgeFixture.newAppSide();
            app.apply("failing", failing);
            end = (Runnable) app.apply("subscribe", Bridge.METRICS);
            loader = new WeakReference<ClassLoader>(app.getClass().getClassLoader());
        }
    }

    @Test
    public void theLoaderOfASubscriberIsCollectedAfterTheEnd() throws Exception {
        Subscribed app = new Subscribed(false);
        collector.run();
        System.gc();
        assertNotNull("held while subscribed", app.loader.get());

        app.end.run();
        assertTrue("the class loader is not collected", BridgeFixture.gone(app.loader));
    }

    @Test
    public void theLoaderOfASubscriberThatFailedIsCollectedAfterTheEnd() throws Exception {
        Subscribed app = new Subscribed(true);
        collector.run();
        collector.run();
        assertEquals(3, bridge.errors());
        List<String> warnings = bridge.lines(ZorkaLogLevel.WARN);
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0), warnings.get(0).startsWith("WARN The service metrics failed: ")
                && warnings.get(0).endsWith("[with stack trace]"));

        app.end.run();
        assertTrue("the class loader is not collected", BridgeFixture.gone(app.loader));
    }
}
