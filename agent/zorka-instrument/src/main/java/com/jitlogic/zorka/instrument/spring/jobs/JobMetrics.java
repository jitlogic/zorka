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

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.GaugeMetric;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.SpyProcessor;

/**
 * Probe Group {@code jobs} and the one declaration of the {@code job.*} metrics, for the Module of every job library.
 * Each accessor declares its metric at the first call, so a Module declares only what it uses; call it while the
 * Module is created. While the group is off ({@code jobs.instrument = no}) every handle is inert.
 *
 * <p>A job name is a label: it must be bounded by the code or the configuration of the application.</p>
 */
public final class JobMetrics {

    /** Name of the Probe Group. */
    public static final String GROUP = "jobs";

    /** Attribute and label: the scheduler or job library. */
    public static final String JOB_SYSTEM = "job.system";
    /** Attribute and label: the name of the job. */
    public static final String JOB_NAME = "job.name";
    /** Attribute and label: the name of a step of a job. */
    public static final String STEP_NAME = "job.step.name";
    /** Label of {@link #stepItems}: what became of the items. */
    public static final String ITEM_OUTCOME = "job.step.item.outcome";

    /** {@link #JOB_SYSTEM} of Spring's {@code @Scheduled}. */
    public static final String SPRING_SCHEDULING = "spring.scheduling";
    /** {@link #JOB_SYSTEM} of Quartz. */
    public static final String QUARTZ = "quartz";
    /** {@link #JOB_SYSTEM} of Spring Batch. */
    public static final String SPRING_BATCH = "spring.batch";
    /** {@link #JOB_SYSTEM} of Spring Cloud Task. */
    public static final String SPRING_CLOUD_TASK = "spring.cloud.task";

    private final ProbeGroup group;

    private CallMetric duration;
    private CallMetric scheduleDelay;
    private CounterMetric misfires;
    private GaugeMetric lastSuccess;
    private CallMetric stepDuration;
    private CounterMetric stepItems;

    public JobMetrics(ModuleContext ctx) {
        this.group = ctx.group(GROUP);
    }

    /** @return Probe Group {@code jobs}, for the Probes of the Module */
    public ProbeGroup group() {
        return group;
    }

    /** {@code job.duration}: runs, their time and errors, by {@link #JOB_SYSTEM} and {@link #JOB_NAME}. */
    public synchronized CallMetric duration() {
        if (duration == null) {
            duration = group.metrics().call("job.duration", "s", "job", JOB_SYSTEM, JOB_NAME);
        }
        return duration;
    }

    /** {@code job.schedule.delay}: from the planned to the actual start, by system and name. */
    public synchronized CallMetric scheduleDelay() {
        if (scheduleDelay == null) {
            scheduleDelay = group.metrics().call("job.schedule.delay", "s", "job.schedule.delay", JOB_SYSTEM, JOB_NAME);
        }
        return scheduleDelay;
    }

    /** {@code job.misfires}: planned runs that did not start in time, by system and name. */
    public synchronized CounterMetric misfires() {
        if (misfires == null) {
            misfires = group.metrics().counter("job.misfires", "{misfire}", "job.misfires", JOB_SYSTEM, JOB_NAME);
        }
        return misfires;
    }

    /** {@code job.last_success.time}: end of the last run without an error in epoch seconds, by system and name. */
    public synchronized GaugeMetric lastSuccess() {
        if (lastSuccess == null) {
            lastSuccess = group.metrics().gauge("job.last_success.time", "s", "job.last_success.time",
                JOB_SYSTEM, JOB_NAME);
        }
        return lastSuccess;
    }

    /** {@code job.step.duration}: runs of a step, their time and errors, by job and step name. */
    public synchronized CallMetric stepDuration() {
        if (stepDuration == null) {
            stepDuration = group.metrics().call("job.step.duration", "s", "job.step.duration", JOB_NAME, STEP_NAME);
        }
        return stepDuration;
    }

    /** {@code job.step.items}: items a step handled, by job name, step name and {@link #ITEM_OUTCOME}. */
    public synchronized CounterMetric stepItems() {
        if (stepItems == null) {
            stepItems = group.metrics().counter("job.step.items", "{item}", "job.step.items",
                JOB_NAME, STEP_NAME, ITEM_OUTCOME);
        }
        return stepItems;
    }

    /**
     * For {@code onReturn}: the job of the two record fields has just succeeded ({@link #lastSuccess}). A record
     * without a string in both of them is passed on without an update.
     *
     * @param systemField record field with the {@link #JOB_SYSTEM} value
     * @param nameField   record field with the {@link #JOB_NAME} value
     */
    public SpyProcessor successStats(String systemField, String nameField) {
        final GaugeMetric gauge = lastSuccess();
        return rec -> {
            Object system = rec.get(systemField);
            Object name = rec.get(nameField);
            if (system instanceof String && name instanceof String) {
                success(gauge, (String) system, (String) name);
            }
            return rec;
        };
    }

    /** The job has just succeeded: the direct form of {@link #successStats}. */
    public void recordSuccess(String system, String name) {
        success(lastSuccess(), system, name);
    }

    private static void success(GaugeMetric gauge, String system, String name) {
        gauge.set(System.currentTimeMillis() / 1000.0, system, name);
    }
}
