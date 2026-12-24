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
package com.jitlogic.zorka.instrument.logging;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;

import java.util.Map;

/**
 * Log events by level (Module {@code logging}, Probe Group {@code logging}): the counter {@code logging.events} of the
 * events Logback and Log4j2 dispatch to their appenders. No Span. Probes read only the level of the event.
 *
 * <p>Both Probes share one re-entry guard, so an event counts once, also when an appender logs it on to the other
 * backend.</p>
 */
public class LoggingModule extends AgentModule {

    static final String GROUP = "logging";

    /** Re-entry guard of both Probes. */
    static final String GUARD = "logging.dispatch";

    static final String F_EVENT = "LOG_EVENT";
    static final String F_PREDICATE = "LOG_PREDICATE";
    static final String F_LEVEL = "LOG_LEVEL";

    public LoggingModule(ModuleContext ctx) {
        super(ctx);
        Spy spy = ctx.spy();
        ProbeGroup group = ctx.group(GROUP);
        CounterMetric events = group.metrics().counter("logging.events", "{event}", "logging.events", "logging.level");

        group.add(spy.instrument("LOGBACK_EVENTS").guard(GUARD)
            .include(spy.byMethod(Spy.AC_PUBLIC, "ch.qos.logback.classic.Logger", "callAppenders", "void",
                "ch.qos.logback.classic.spi.ILoggingEvent", Spy.SM_NOARGS))
            .onEnter(spy.fetchArg(F_EVENT, 1), logbackLevel(ctx.dyn()), spy.count(events, F_LEVEL)));

        group.add(spy.instrument("LOG4J2_EVENTS").guard(GUARD)
            .include(spy.byMethod(0, "org.apache.logging.log4j.core.config.LoggerConfig", "processLogEvent", "void",
                "org.apache.logging.log4j.core.LogEvent",
                "org.apache.logging.log4j.core.config.LoggerConfig$LoggerConfigPredicate", Spy.SM_NOARGS))
            .onEnter(spy.fetchArg(F_EVENT, 1), spy.fetchArg(F_PREDICATE, 2), log4jLevel(ctx.dyn()),
                spy.count(events, F_LEVEL)));
    }

    /** @return {@code LOG_LEVEL} from the Logback event; drops a record whose level is none of an event */
    static SpyProcessor logbackLevel(final Dyn dyn) {
        return rec -> {
            Object name = dyn.call(dyn.call(rec.get(F_EVENT), "getLevel"), "toString");
            return withLevel(rec, name instanceof String ? logbackLabel((String) name) : null);
        };
    }

    /**
     * @return {@code LOG_LEVEL} from the standard level of the Log4j2 event; drops the pass of an async config's
     *         background thread ({@code ASYNCHRONOUS_ONLY}: the caller's pass counted the event)
     */
    static SpyProcessor log4jLevel(final Dyn dyn) {
        return rec -> {
            Object predicate = rec.get(F_PREDICATE);
            if (predicate != null && (!(predicate instanceof Enum)
                    || "ASYNCHRONOUS_ONLY".equals(((Enum<?>) predicate).name()))) {
                return null;
            }
            Object level = dyn.call(dyn.call(rec.get(F_EVENT), "getLevel"), "getStandardLevel");
            return withLevel(rec, level instanceof Enum ? log4jLabel(((Enum<?>) level).name()) : null);
        };
    }

    private static Map<String, Object> withLevel(Map<String, Object> rec, String level) {
        if (level == null) {
            return null;
        }
        rec.put(F_LEVEL, level);
        return rec;
    }

    private static String logbackLabel(String level) {
        switch (level) {
            case "ERROR": return "error";
            case "WARN": return "warn";
            case "INFO": return "info";
            case "DEBUG": return "debug";
            case "TRACE": return "trace";
            default: return null;
        }
    }

    private static String log4jLabel(String standardLevel) {
        switch (standardLevel) {
            case "OFF":
            case "FATAL": return "fatal";
            case "ALL": return "trace";
            default: return logbackLabel(standardLevel);
        }
    }
}
