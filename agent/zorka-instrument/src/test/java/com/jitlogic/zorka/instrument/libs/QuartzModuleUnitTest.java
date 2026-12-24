package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.libs.fake.FakeJob;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.LogCapture;
import org.junit.After;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** {@code libs/quartz}: Span names, the metric {@code job.duration} (family {@code job}) and the obsolete keys. */
public class QuartzModuleUnitTest {

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    private InstrumentFixture start(String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).modules("libs/quartz");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
        return fixture;
    }

    private static Map<String, Object> rec() {
        return rec(new FakeJob("sample.Job", "DEFAULT"));
    }

    private static Map<String, Object> rec(FakeJob job) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("CTX", job);
        rec.put("T", 3000000L);
        return rec;
    }

    @Test
    public void jobSpanHasJobSystemAndRenamedAttributes() {
        start();

        fixture.run("QUARTZ_JOB_EXECUTE", rec(), SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);

        Map<String, Object> a = fixture.traceAttrs();
        assertEquals(TraceTypes.JOB, fixture.traceType());
        assertEquals(a.toString(), "quartz", a.get("job.system"));
        assertEquals("sample.Job", a.get("job.name"));
        assertEquals("DEFAULT", a.get("job.group"));
        assertEquals("2", String.valueOf(a.get("job.refire_count")));
        assertEquals("nightly", a.get("job.description"));
        assertEquals("inst-1", a.get("job.instance.id"));
        for (String k : new String[]{"job.fire_time", "job.scheduled_time", "job.next_fire_time", "job.recovering",
            "job.quartz.durable", "job.quartz.persist_data", "process.pid"}) {
            assertTrue(k + " in " + a, a.containsKey(k));
        }
        for (String k : a.keySet()) {
            assertFalse(k, k.equals("job.type") || k.startsWith("job.refire.") || k.startsWith("job.fire.")
                || k.startsWith("job.scheduled.") || k.startsWith("job.next.") || k.equals("job.durable")
                || k.equals("job.persist") || k.equals("job.volatile") || k.equals("job.synchronized")
                || k.equals("job.stateful"));
        }
    }

    private Map<String, Object> attrs(FakeJob job) {
        fixture.run("QUARTZ_JOB_EXECUTE", rec(job), SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
        return fixture.traceAttrs();
    }

    @Test
    public void theAttributesOfOneQuartzVersionAreReadWithItsGetters() {
        start();

        assertEquals("true", attrs(new FakeJob.V23("j", "g")).get("job.quartz.concurrency_disallowed"));
        assertEquals("true", attrs(new FakeJob.V25("j", "g")).get("job.quartz.concurrency_disallowed"));
        Map<String, Object> v1 = attrs(new FakeJob.V1("j", "g"));
        assertEquals("false", v1.get("job.quartz.stateful"));
        assertEquals("false", v1.get("job.quartz.volatile"));
    }

    @Test
    public void presentTimesAreTheTextOfTheDate() {
        start();

        Map<String, Object> a = attrs(new FakeJob("j", "g"));

        assertEquals(new Date(1700000000000L).toString(), a.get("job.scheduled_time"));
        assertEquals(new Date(1700000060000L).toString(), a.get("job.next_fire_time"));
    }

    @Test
    public void jobCallIsCountedInJobDurationByJobName() {
        start();

        fixture.run("QUARTZ_JOB_EXECUTE", rec(), SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);

        assertEquals(1L, fixture.zabbix("job.calls[quartz,sample.Job]"));
        assertEquals(0L, fixture.zabbix("job.errors[quartz,sample.Job]"));
        assertEquals(1L, fixture.zabbix("job.calls[]"));
        String discovery = String.valueOf(fixture.zabbix("job.discovery"));
        assertTrue(discovery, discovery.contains("sample.Job") && discovery.contains("quartz"));
    }

    @Test
    public void failedJobIsCountedAsAnError() {
        start();
        Map<String, Object> rec = rec();
        rec.put("ERR", new IllegalStateException("boom"));

        fixture.run("QUARTZ_JOB_EXECUTE", rec, SpyLib.ON_ENTER, SpyLib.ON_ERROR, SpyLib.ON_SUBMIT);

        assertEquals(1L, fixture.zabbix("job.errors[quartz,sample.Job]"));
    }

    @Test
    public void noKeysOfTheOldStatisticsAreLeft() {
        start();

        assertNull(fixture.agent().getZabbixKeyRegistry().lookup("quartz.discovery"));
        for (String name : fixture.agent().getZabbixKeyRegistry().names()) {
            assertFalse(name, name.startsWith("quartz."));
        }
    }

    @Test
    public void eachObsoleteKeyWarnsOnce() {
        String[] keys = {"quartz.trace", "quartz.trace.time", "quartz.stats", "quartz.stats.mbean"};
        try (LogCapture log = LogCapture.start()) {
            start("quartz.trace", "no", "quartz.trace.time", "5", "quartz.stats", "no",
                "quartz.stats.mbean", "zorka:type=ZorkaStats,name=Mine");

            for (String key : keys) {
                List<String> w = new ArrayList<String>();
                for (String l : log.lines(ZorkaLogLevel.WARN)) {
                    if (l.contains("'" + key + "' is obsolete and ignored")) {
                        w.add(l);
                    }
                }
                assertEquals(key + " in " + w, 1, w.size());
            }
        }
    }
}
