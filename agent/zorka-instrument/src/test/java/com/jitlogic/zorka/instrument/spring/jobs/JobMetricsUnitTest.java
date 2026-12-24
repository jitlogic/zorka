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
package com.jitlogic.zorka.instrument.spring.jobs;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.ModuleSnapshot;
import org.junit.After;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

/** The declarations of {@link JobMetrics} as a Module of group {@code jobs} sees them, and {@code successStats}. */
public class JobMetricsUnitTest {

    private static final String LAST_SUCCESS = "job_last_success_time_seconds";

    /** A Module that uses no metric until a test asks for one. */
    public static class Jobs extends AgentModule {
        final ModuleContext ctx;
        final JobMetrics metrics;

        public Jobs(ModuleContext ctx) {
            super(ctx);
            this.ctx = ctx;
            this.metrics = new JobMetrics(ctx);
        }
    }

    private static final ModuleCatalog.Entry ENTRY =
        ModuleCatalog.entry("test/jobs", Jobs.class.getName(), ctx -> new Jobs(ctx));

    private final GaugeScrape scrape = new GaugeScrape();
    private InstrumentFixture f;
    private Jobs jobs;

    private JobMetrics start(String... props) {
        InstrumentFixture.Builder b = GaugeScrape.props(InstrumentFixture.builder()
            .catalog(BuiltinModules.catalog(), ModuleCatalog.of(ENTRY)).modules("test/jobs", "metrics"));
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        scrape.attach(f);
        jobs = f.module(Jobs.class);
        return jobs.metrics;
    }

    @After
    public void stopAgent() throws Exception {
        if (f != null) {
            f.close();
        }
        scrape.close();
    }

    private List<String> declared() {
        return ModuleSnapshot.lines(f, ENTRY).stream()
            .filter(l -> l.startsWith("metric ") && l.contains(" job.")).collect(Collectors.toList());
    }

    private static Map<String, Object> rec(String... fields) {
        Map<String, Object> rec = new HashMap<String, Object>();
        for (int i = 0; i < fields.length; i += 2) {
            rec.put(fields[i], fields[i + 1]);
        }
        return rec;
    }

    @Test
    public void aModuleDeclaresOnlyTheMetricsItAsksFor() {
        JobMetrics m = start();
        assertEquals(Collections.emptyList(), declared());

        m.duration();

        assertEquals(Collections.singletonList(
            "metric call job.duration unit=s zabbix=job labels=job.system,job.name group=jobs"), declared());
    }

    @Test
    public void everyAccessorDeclaresItsMetricOnce() {
        JobMetrics m = start();

        assertSame(m.duration(), m.duration());
        assertSame(m.scheduleDelay(), m.scheduleDelay());
        assertSame(m.misfires(), m.misfires());
        assertSame(m.lastSuccess(), m.lastSuccess());
        assertSame(m.stepDuration(), m.stepDuration());
        assertSame(m.stepItems(), m.stepItems());

        assertEquals(Arrays.asList(
            "metric call job.duration unit=s zabbix=job labels=job.system,job.name group=jobs",
            "metric call job.schedule.delay unit=s zabbix=job.schedule.delay labels=job.system,job.name group=jobs",
            "metric call job.step.duration unit=s zabbix=job.step.duration labels=job.name,job.step.name group=jobs",
            "metric counter job.misfires unit={misfire} zabbix=job.misfires labels=job.system,job.name group=jobs",
            "metric counter job.step.items unit={item} zabbix=job.step.items"
                + " labels=job.name,job.step.name,job.step.item.outcome group=jobs",
            "metric gauge job.last_success.time unit=s zabbix=job.last_success.time labels=job.system,job.name"
                + " group=jobs"), declared());
        assertEquals(0, f.configErrors());
    }

    @Test
    public void aModuleLevelDeclarationOfTheDurationIsTheSameMetric() {
        JobMetrics m = start();
        CallMetric other = jobs.ctx.metrics().call("job.duration", "s", "job", "job.system", "job.name");

        m.duration().record(1000000L, null, JobMetrics.QUARTZ, "nightly");
        other.record(1000000L, null, JobMetrics.QUARTZ, "nightly");

        assertEquals(2, scrape.value("job_duration_seconds_count", "job_system=\"quartz\"", "job_name=\"nightly\""), 0);
        assertEquals(0, f.configErrors());
    }

    @Test
    public void successStatsSetsTheWallClockInSeconds() {
        SpyProcessor stats = start().successStats("SYS", "NAME");
        Map<String, Object> rec = rec("SYS", JobMetrics.SPRING_SCHEDULING, "NAME", "Foo.tick");

        double before = System.currentTimeMillis() / 1000.0;
        assertSame(rec, stats.process(rec));

        assertEquals(before, scrape.value(LAST_SUCCESS, "job_system=\"spring.scheduling\"", "job_name=\"Foo.tick\""), 1);
    }

    @Test
    public void successStatsSkipsARecordWithoutSystemOrName() {
        SpyProcessor stats = start().successStats("SYS", "NAME");

        for (Map<String, Object> rec : Arrays.asList(rec(), rec("SYS", "quartz"), rec("NAME", "x"),
            rec("SYS", "quartz", "NAME", null))) {
            assertSame(rec, stats.process(rec));
        }

        assertEquals(Collections.emptyList(), GaugeScrape.containing(scrape.collected(), LAST_SUCCESS + "{"));
    }

    @Test
    public void recordSuccessSetsTheWallClockInSeconds() {
        JobMetrics m = start();

        double before = System.currentTimeMillis() / 1000.0;
        m.recordSuccess(JobMetrics.SPRING_BATCH, "import");

        assertEquals(before, scrape.value(LAST_SUCCESS, "job_system=\"spring.batch\"", "job_name=\"import\""), 1);
    }

    @Test
    public void nothingIsDeclaredOrStoredWhileTheGroupIsOff() {
        JobMetrics m = start("jobs.instrument", "no");

        m.duration().record(1L, null, "quartz", "x");
        m.scheduleDelay().record(1L, null, "quartz", "x");
        m.misfires().add(1, "quartz", "x");
        m.lastSuccess().set(1, "quartz", "x");
        m.stepDuration().record(1L, null, "x", "s");
        m.stepItems().add(1, "x", "s", "read");
        m.recordSuccess("quartz", "x");
        Map<String, Object> rec = rec("SYS", "quartz", "NAME", "x");
        assertSame(rec, m.successStats("SYS", "NAME").process(rec));

        assertEquals(Collections.emptyList(), declared());
        assertEquals(Collections.emptyList(), GaugeScrape.containing(scrape.collected(), "job_"));
    }
}
