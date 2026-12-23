package com.jitlogic.zorka.instrument.messaging;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.ZorkaLib;
import com.jitlogic.zorka.core.integ.HttpTextEndpoint;
import com.jitlogic.zorka.core.perfmon.PerfMonLib;
import com.jitlogic.zorka.core.test.support.TestTaskScheduler;
import com.jitlogic.zorka.core.util.TaskScheduler;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.test.modules.MessagingTestModules.Messaging;
import com.jitlogic.zorka.instrument.test.modules.TestModules;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import javax.management.MBeanServerBuilder;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;

/**
 * {@link MessagingMetrics} through the fixture Module {@code test/messaging}: one shared metric across Probe Groups
 * and the Module, label fields set or absent, error type, and processors that never throw. Prometheus text of a push
 * output the test adds.
 */
public class MessagingMetricsUnitTest {

    private static final String OPERATION_COUNT = "messaging_client_operation_duration_seconds_count";
    private static final String PROCESS_COUNT = "messaging_process_duration_seconds_count";
    private static final String SENT = "messaging_client_sent_messages_total";
    private static final String CONSUMED = "messaging_client_consumed_messages_total";

    private TaskScheduler savedScheduler;
    private TestTaskScheduler taskScheduler;
    private InstrumentFixture f;
    private HttpTextEndpoint endpoint;
    private Messaging m;
    private long errorsBefore;

    @Before
    public void setUp() {
        savedScheduler = TaskScheduler.instance();
        taskScheduler = TestTaskScheduler.instance();
        f = InstrumentFixture.builder()
            .catalog(BuiltinModules.catalog(), TestModules.messaging()).tracer(true)
            .modules("test/messaging", "metrics")
            .prop("metrics", "yes")
            .prop("prometheus", "yes")
            .prop("zorka.mbs.autoregister", "no")
            .prop("metrics.attr.exclude", "host")
            .start();
        ZorkaLib zorka = f.agent().getZorkaLib();
        zorka.registerMbs("java", new MBeanServerBuilder().newMBeanServer("test", null, null));
        PerfMonLib perfmon = f.agent().getPerfMonLib();
        Map<String, String> cattr = zorka.mapCfg("metrics.attr.set");
        endpoint = perfmon.httpTextEndpoint("/metrics", 20000, "\n");
        f.agent().getTracerLib().output(perfmon.prometheusPushOutput(zorka.mapCfg("prometheus"), cattr,
            perfmon.attrFilter(cattr, zorka.listCfg("metrics.attr.include"), zorka.listCfg("metrics.attr.exclude")),
            perfmon.sampleFilter(zorka.mapCfg("metrics.filter.include"), zorka.mapCfg("metrics.filter.exclude")),
            endpoint));
        m = f.module(Messaging.class);
        errorsBefore = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
    }

    @After
    public void tearDown() throws Exception {
        if (f != null) {
            f.close();
        }
        Field instance = TaskScheduler.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, savedScheduler);
    }

    private List<String> scrape(String prefix) {
        taskScheduler.runCycle("*");
        String text = endpoint.handle(HttpMessage.GET("/metrics")).getBodyAsString();
        List<String> lines = new ArrayList<String>();
        for (String l : text.split("\n")) {
            if (l.startsWith(prefix)) {
                lines.add(l);
            }
        }
        Collections.sort(lines);
        return lines;
    }

    private static double value(String line) {
        return Double.parseDouble(line.substring(line.lastIndexOf(' ') + 1));
    }

    private static Map<String, Object> rec(Object... kv) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("T", 1000000L);
        for (int i = 0; i < kv.length; i += 2) {
            rec.put((String) kv[i], kv[i + 1]);
        }
        return rec;
    }

    private Map<String, Object> full() {
        return rec(MessagingMetrics.SYSTEM, "kafka", MessagingMetrics.OPERATION, "publish",
            MessagingMetrics.DESTINATION, "orders", MessagingMetrics.GROUP, "billing");
    }

    @Test
    public void labelAttributeNamesAreTheRecordFieldNames() {
        assertEquals("messaging.system", MessagingMetrics.SYSTEM);
        assertEquals("messaging.operation.name", MessagingMetrics.OPERATION);
        assertEquals("messaging.destination.name", MessagingMetrics.DESTINATION);
        assertEquals("messaging.consumer.group.name", MessagingMetrics.GROUP);
    }

    @Test
    public void declarationsOfGroupsAndModuleAreOneSharedMetricEach() {
        m.a.operationStats(m.spy, "T").process(full());
        m.b.operationStats(m.spy, "T").process(full());
        m.module.operationStats(m.spy, "T").process(full());
        m.a.processStats(m.spy, "T").process(full());
        m.b.processStats(m.spy, "T").process(full());
        m.module.processStats(m.spy, "T").process(full());
        m.a.countSent(m.spy).process(full());
        m.b.countSent(m.spy).process(full());
        m.module.countSent(m.spy).process(full());
        m.a.countConsumed(m.spy).process(full());
        m.b.countConsumed(m.spy).process(full());
        m.module.countConsumed(m.spy).process(full());

        for (String name : Arrays.asList(OPERATION_COUNT, PROCESS_COUNT, SENT, CONSUMED)) {
            List<String> lines = scrape(name);
            assertEquals(name + " " + lines, 1, lines.size());
            assertEquals(name, 3.0, value(lines.get(0)), 0);
        }
        assertEquals(0, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS) - errorsBefore);
        assertEquals(0, f.configErrors());
    }

    @Test
    public void callProcessorsGiveOneSeriesWithTheFourLabels() {
        m.a.operationStats(m.spy, "T").process(full());
        m.a.processStats(m.spy, "T").process(full());

        assertEquals(Arrays.asList(OPERATION_COUNT + "{messaging_system=\"kafka\",messaging_operation_name=\"publish\","
            + "messaging_destination_name=\"orders\",messaging_consumer_group_name=\"billing\"} 1"),
            scrape(OPERATION_COUNT));
        assertEquals(1, scrape(PROCESS_COUNT).size());
    }

    @Test
    public void counterProcessorsGiveOneSeriesWithTheFourLabels() {
        m.a.countSent(m.spy).process(full());
        m.a.countConsumed(m.spy).process(full());

        assertEquals(Arrays.asList(SENT + "{messaging_system=\"kafka\",messaging_operation_name=\"publish\","
            + "messaging_destination_name=\"orders\",messaging_consumer_group_name=\"billing\"} 1"), scrape(SENT));
        assertEquals(1, scrape(CONSUMED).size());
    }

    @Test
    public void fieldsLeftUnsetLeaveTheirLabelsAbsent() {
        Map<String, Object> r = rec(MessagingMetrics.SYSTEM, "jms", MessagingMetrics.OPERATION, "send");
        assertSame(r, m.a.operationStats(m.spy, "T").process(r));
        m.a.countSent(m.spy).process(rec(MessagingMetrics.SYSTEM, "jms", MessagingMetrics.GROUP, null,
            MessagingMetrics.DESTINATION, "q"));

        assertEquals(Arrays.asList(OPERATION_COUNT + "{messaging_system=\"jms\",messaging_operation_name=\"send\"} 1"),
            scrape(OPERATION_COUNT));
        assertEquals(Arrays.asList(SENT + "{messaging_system=\"jms\",messaging_destination_name=\"q\"} 1"),
            scrape(SENT));
        assertFalse("fields the processor added are removed", r.containsKey(MessagingMetrics.DESTINATION));
        assertFalse(r.containsKey(MessagingMetrics.GROUP));
        assertFalse("ERROR_TYPE is not left in a record that lacked it", r.containsKey(Spy.ERROR_TYPE));
    }

    @Test
    public void failedSendCountsWithItsErrorTypeLast() {
        m.a.countSent(m.spy).process(full());
        Map<String, Object> failed = full();
        failed.put(Spy.ERROR_TYPE, "x.Err");
        m.a.countSent(m.spy).process(failed);

        String base = SENT + "{messaging_system=\"kafka\",messaging_operation_name=\"publish\","
            + "messaging_destination_name=\"orders\",messaging_consumer_group_name=\"billing\"";
        assertEquals("sorted lines", Arrays.asList(base + ",error_type=\"x.Err\"} 1", base + "} 1"), scrape(SENT));
        assertEquals("the record is left as it was", "x.Err", failed.get(Spy.ERROR_TYPE));
    }

    @Test
    public void asyncEndOfAThrowableGivesTheSendItsErrorType() {
        Object key = new Object();
        f.agent().getTracerLib().asyncSpanBegin("t", key);
        Map<String, Object> r = full();
        r.put("KEY", key);
        r.put("ERR", new java.io.IOException());

        f.agent().getTracerLib().asyncEnd("KEY", "ERR").process(r);
        m.a.countSent(m.spy).process(r);

        List<String> lines = scrape(SENT);
        assertEquals(lines.toString(), 1, lines.size());
        assertEquals(lines.toString(), true, lines.get(0).endsWith(",error_type=\"java.io.IOException\"} 1"));
    }

    @Test
    public void zabbixSentKeysSumOverErrorType() {
        m.a.countSent(m.spy).process(full());
        Map<String, Object> failed = full();
        failed.put(Spy.ERROR_TYPE, "x.Err");
        m.a.countSent(m.spy).process(failed);

        assertEquals("{\"data\":[{\"{#MESSAGING_SYSTEM}\":\"kafka\",\"{#MESSAGING_OPERATION_NAME}\":\"publish\","
            + "\"{#MESSAGING_DESTINATION_NAME}\":\"orders\",\"{#MESSAGING_CONSUMER_GROUP_NAME}\":\"billing\"}]}",
            f.zabbix("messaging.sent.discovery[]"));
        assertEquals(2L, f.zabbix("messaging.sent.count[kafka,publish,orders,billing]"));
        assertEquals(2L, f.zabbix("messaging.sent.count[]"));
    }

    @Test
    public void failedCallHasItsErrorType() {
        Map<String, Object> r = full();
        r.put(".STAGES", 1 << Spy.ON_ERROR);
        r.put(Spy.ERROR_TYPE, "java.io.IOException");
        m.a.operationStats(m.spy, "T").process(r);

        List<String> lines = scrape(OPERATION_COUNT);
        assertEquals(lines.toString(), 1, lines.size());
        assertEquals(lines.toString(), true, lines.get(0).contains("error_type=\"java.io.IOException\""));
    }

    @Test
    public void recordWithoutTimeUpdatesNothingAndIsReturned() {
        Map<String, Object> r = full();
        r.remove("T");
        assertSame(r, m.a.operationStats(m.spy, "T").process(r));
        assertEquals(0, scrape(OPERATION_COUNT).size());
    }

    @Test
    public void processorsNeverThrow() {
        Map<String, Object> t = new ThrowingMap(full());
        assertSame(t, m.a.operationStats(m.spy, "T").process(t));
        assertSame(t, m.a.processStats(m.spy, "T").process(t));
        assertSame(t, m.a.countSent(m.spy).process(t));
        assertSame(t, m.a.countConsumed(m.spy).process(t));
    }

    /** A record whose every read and write throws. */
    private static class ThrowingMap extends HashMap<String, Object> {
        ThrowingMap(Map<String, Object> m) {
            super(m);
        }

        @Override
        public Object get(Object key) {
            throw new IllegalStateException("get");
        }

        @Override
        public Object put(String key, Object value) {
            throw new IllegalStateException("put");
        }

        @Override
        public boolean containsKey(Object key) {
            throw new IllegalStateException("containsKey");
        }

        @Override
        public Object remove(Object key) {
            throw new IllegalStateException("remove");
        }
    }

    /** A record without {@code T}'s value: reading it throws after the missing fields were put. */
    private static class ThrowingTime extends HashMap<String, Object> {
        ThrowingTime(Map<String, Object> m) {
            super(m);
        }

        @Override
        public Object get(Object key) {
            if ("T".equals(key)) {
                throw new IllegalStateException("T");
            }
            return super.get(key);
        }
    }

    @Test
    public void theFieldsAddedAreRemovedWhenTheStatisticsThrow() {
        for (String present : new String[]{MessagingMetrics.SYSTEM, MessagingMetrics.OPERATION,
            MessagingMetrics.DESTINATION, MessagingMetrics.GROUP}) {
            Map<String, Object> r = new ThrowingTime(rec(present, null));
            Set<String> before = new HashSet<String>(r.keySet());

            assertSame(r, m.a.operationStats(m.spy, "T").process(r));

            assertEquals("a field present with null stays", before, r.keySet());
        }
        assertEquals(0, scrape(OPERATION_COUNT).size());
    }
}
