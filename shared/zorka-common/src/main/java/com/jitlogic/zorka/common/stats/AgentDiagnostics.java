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

package com.jitlogic.zorka.common.stats;

import com.jitlogic.zorka.common.util.ZorkaUtil;

import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

public class AgentDiagnostics {

    public static final int METHODS_INSTRUMENTED = 0;
    public static final int SPY_ERRORS = 1;
    public static final int TRACER_ERRORS = 2;
    public static final int AGENT_REQUESTS = 3;
    public static final int AGENT_ERRORS = 4;
    public static final int AGENT_TIME = 5;
    public static final int TRAPS_SUBMITTED = 6;
    public static final int TRAPS_SENT = 7;
    public static final int TRAPS_DROPPED = 8;
    public static final int ZABBIX_REQUESTS = 9;
    public static final int ZABBIX_ERRORS = 10;
    public static final int ZABBIX_TIME = 11;
    public static final int PMON_CYCLES = 12;
    public static final int PMON_TIME = 13;
    public static final int PMON_PACKETS_SENT = 14;
    public static final int PMON_SAMPLES_SENT = 15;
    public static final int PMON_WARNINGS = 16;
    public static final int PMON_ERRORS = 17;
    public static final int PMON_NULLS = 18;
    public static final int PMON_QUERIES = 19;
    public static final int TRACES_SUBMITTED = 20;
    public static final int TRACES_DROPPED = 21;
    public static final int METRICS_CREATED = 22;
    public static final int AVG_CNT_ERRORS = 23;
    public static final int AVG_CNT_CREATED = 24;
    public static final int CONFIG_ERRORS = 25;
    public static final int SPY_SUBMISSIONS = 26;
    public static final int ZORKA_STATS_CREATED = 27;
    public static final int ZICO_PACKETS_SENT = 28;
    public static final int ZICO_PACKETS_DROPPED = 29;  // Packets dropped due to queue overflow
    public static final int ZICO_PACKETS_LOST = 30;     // Packets lost due to communication errors
    public static final int ZICO_RECONNECTS = 31;       // ZICO reconnects
    public static final int TUNER_CALLS      = 32;
    public static final int TUNER_DROPS      = 33;
    public static final int TUNER_ECALLS     = 34;
    public static final int TUNER_LCALLS     = 35;
    public static final int TUNER_CYCLES     = 36;
    public static final int TUNER_EXCLUSIONS = 37;
    /** Errors of Extension Modules (processors, Zabbix Keys, scheduled tasks); not reset on reload. */
    public static final int EXT_ERRORS       = 38;
    /** Async Spans begun. */
    public static final int ASYNC_BEGUN      = 39;
    /** Async Spans ended (found open, emitted or dropped). */
    public static final int ASYNC_ENDED      = 40;
    /**
     * Async table entries removed because older than {@code tracer.async.timeout}, or than a longer limit of their own
     * ({@code http.stream.timeout} for open streams); never emitted.
     */
    public static final int ASYNC_EXPIRED    = 41;
    /** Async table entries removed because their key object was garbage collected; never emitted. */
    public static final int ASYNC_COLLECTED  = 42;
    /** Async table begins refused at {@code tracer.async.max}, and group members dropped beyond the pending limit. */
    public static final int ASYNC_OVERFLOW   = 43;
    /** Context hand-off entries stored or rebound at a submit point. */
    public static final int HAND_OFFS        = 44;
    /** Child Spans begun by {@code resume}. */
    public static final int RESUMES          = 45;
    /** {@code resume} calls that found no live hand-off or Async Span entry for their key. */
    public static final int RESUME_MISSES    = 46;
    /** Updates of declared metrics counted in an overflow series because the metric reached {@code metrics.series.max}. */
    public static final int METRIC_OVERFLOWS = 47;
    /** Objects not tracked by a state gauge set because it already held {@code metrics.series.max} live objects. */
    public static final int STATE_DROPPED    = 48;
    /** Failures of the services that the Embedded Agent and its application offer to each other; always 0 in the Standalone Agent. */
    public static final int BRIDGE_ERRORS    = 49;


    private static final String[] counterNames = {
            "MethodsInstrumented",  //  0
            "SpyErrors",            //  1
            "TracerErrors",         //  2
            "AgentRequests",        //  3
            "AgentErrors",          //  4
            "AgentTime",            //  5
            "TrapsSubmitted",       //  6
            "TrapsSent",            //  7
            "TrapsDropped",         //  8
            "ZabbixRequests",       //  9
            "ZabbixErrors",         // 10
            "ZabbixTime",           // 11
            "PerfMonCycles",        // 12
            "PerfMonTime",          // 13
            "PerfPacketsSent",      // 14
            "PerfSamplesSent",      // 15
            "PerfMonWarnings",      // 16
            "PerfMonErrors",        // 17
            "PerfMonNulls",         // 18
            "PerfMonQueries",       // 19
            "TracesSubmitted",      // 20
            "TracesDropped",        // 21
            "MetricsCreated",       // 22
            "AvgCounterErrors",     // 23
            "AvgCountersCreated",   // 24
            "ConfigErrors",         // 25
            "SpySubmissions",       // 26
            "ZorkaStatsCreated",    // 27
            "ZicoPacketsSent",      // 28
            "ZicoPacketsDropped",   // 29
            "ZicoPacketsLost",      // 30
            "ZicoReconnects",       // 31
            "TunerCalls",           // 32
            "TunerDrops",           // 33
            "TunerECalls",          // 34
            "TunerLCalls",          // 35
            "TunerCycles",          // 36
            "TunerExclusions",      // 37
            "ExtErrors",            // 38
            "AsyncBegun",           // 39
            "AsyncEnded",           // 40
            "AsyncExpired",         // 41
            "AsyncCollected",       // 42
            "AsyncOverflow",        // 43
            "HandOffs",             // 44
            "Resumes",              // 45
            "ResumeMisses",         // 46
            "MetricOverflows",      // 47
            "StateDropped",         // 48
            "BridgeErrors",         // 49
    };


    private static Set<Integer> timeCounters = ZorkaUtil.set(AGENT_TIME, ZABBIX_TIME, PMON_TIME);


    private static AtomicLong[] counters;


    public static void inc(int counter) {
        counters[counter].incrementAndGet();
    }

    public static void inc(boolean cond, int counter) {
        if (cond) {
            counters[counter].incrementAndGet();
        }
    }


    public static void inc(int counter, long delta) {
        counters[counter].addAndGet(delta);
    }


    public static long get(int counter) {
        long v = (counter < counters.length && counter >= 0) ? counters[counter].get() : 0L;
        return timeCounters.contains(counter) ? v / 1000000L : v;
    }

    public static void clear(int counter) {
        counters[counter].set(0);
    }

    public synchronized static void clear() {
        counters = new AtomicLong[counterNames.length];

        for (int i = 0; i < counterNames.length; i++) {
            counters[i] = new AtomicLong(0);
        }
    }

    public static int numCounters() {
        return counterNames.length;
    }

    public static String getName(int counter) {
        return counterNames[counter];
    }

    static {
        clear();
    }
}
