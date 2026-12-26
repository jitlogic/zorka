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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.spy;

import com.jitlogic.zorka.common.util.AgentThread;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.util.ThrowableUtil;
import com.jitlogic.zorka.core.spy.ltracer.TraceHandler;
import com.jitlogic.zorka.core.spy.stracer.STracer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Main submitter contains static methods that can be called directly by
 * instrumentation probes. It forwards requests to actual submitter that
 * can be configured using setSubmitter() method.
 *
 * @author rafal.lewczuk@jitlogic.com
 */
public class MainSubmitter {

    private static final Logger log = LoggerFactory.getLogger(MainSubmitter.class);

    private static final boolean logTrace = "yes".equalsIgnoreCase(System.getProperty("zorka.tracer.full.trace", "no"));

    /**
     * Submitter receiving full submissions
     */
    private static volatile SpySubmitter submitter;

    private static volatile Tracer t;


    /** Raised while a thread is inside {@link #submit}; kept per thread and changed in place. */
    private static final class InSubmit {
        boolean active;
    }

    private static final ThreadLocal<InSubmit> inSubmit = new ThreadLocal<InSubmit>() {
        @Override
        public InSubmit initialValue() {
            return new InSubmit();
        }
    };

    private MainSubmitter() {
    }

    /**
     * This method is called by spy probes.
     *
     * @param stage       entry, return point or error handling point of spy probe
     * @param id          spy context ID
     * @param submitFlags submit flags
     * @param vals        values fetched by probe
     */
    public static void submit(int stage, int id, int submitFlags, Object[] vals) {

        if (Thread.currentThread() instanceof AgentThread) {
            return; // the agent's own traffic is not traced
        }

        if (logTrace) {
            if (log.isTraceEnabled()) {
                log.trace("Submit: id=" + id + ", stage=" + stage);
            }
        }

        InSubmit flag = inSubmit.get();
        if (flag.active) {
            return;
        }

        TraceHandler handler = null;
        try {
            flag.active = true; // before getHandler(): a thread's first call creates the handler
            handler = t.getHandler();
            handler.disable();
            if (submitter != null) {
                submitter.submit(stage, id, submitFlags, vals);
            } else if (log.isDebugEnabled()) {
                log.debug("Skipping submit because submitter is not set.");
            }
        } catch (Throwable e) {
            // This is special case. We must catch everything going out of agent, even OOM errors.
            log.debug("Error submitting value from instrumented code: ", e);
            AgentDiagnostics.inc(AgentDiagnostics.SPY_ERRORS);
        } finally {
            flag.active = false;
            if (handler != null) {
                handler.enable(); // the one disabled above, even if the tracer has been replaced meanwhile
            }
        }
    }


    /**
     * This method is called by tracer probes at method start.
     *
     * @param mid method def id
     */
    public static void traceEnter(int mid) {

        if (Thread.currentThread() instanceof AgentThread) {
            return;
        }

        if (logTrace) {
            if (log.isTraceEnabled()) {
                log.trace("TraceEnter: id=" + mid);
            }
        }

        if (t != null) {
            try {
                t.getHandler().traceEnter(mid, System.nanoTime());
            } catch (Throwable e) {
                // This is special case. We must catch everything going out of agent, even OOM errors.
                log.debug("Error executing traceEnter", e);
                AgentDiagnostics.inc(AgentDiagnostics.TRACER_ERRORS);
            }
        } else if (log.isTraceEnabled()) {
            log.trace("Submitter is null !");
        }

    }


    /**
     * This method is called by tracer probes at method exit.
     */
    public static void traceReturn() {

        if (Thread.currentThread() instanceof AgentThread) {
            return;
        }

        if (logTrace) {
            if (log.isTraceEnabled()) {
                log.trace("TraceReturn:");
            }
        }

        if (t != null) {
            try {
                t.getHandler().traceReturn(System.nanoTime());
            } catch (Throwable e) {
                // This is special case. We must catch everything going out of agent, even OOM errors.
                log.debug("Error executing traceReturn", e);
                AgentDiagnostics.inc(AgentDiagnostics.TRACER_ERRORS);
            }
        } else if (log.isTraceEnabled()) {
            log.trace("Submitter is null !");
        }
    }


    /**
     * This method is called by tracer probes at method error point.
     *
     * @param exception exception thrown
     */
    public static void traceError(Throwable exception) {

        if (Thread.currentThread() instanceof AgentThread) {
            return;
        }

        if (logTrace) {
            if (log.isTraceEnabled()) {
                log.trace("TraceError: " + ThrowableUtil.message(exception));
            }
        }

        if (t != null) {
            try {
                t.getHandler().traceError(exception, System.nanoTime());
            } catch (Throwable e) {
                // This is special case. We must catch everything going out of agent, even OOM errors.
                log.debug("Error executing traceError", e);
                AgentDiagnostics.inc(AgentDiagnostics.TRACER_ERRORS);
            }
        } else if (log.isTraceEnabled()) {
            log.trace("Submitter is null !");
        }
    }


    /**
     * Sets backing spy submitter
     *
     * @param submitter spy submitter
     */
    public synchronized static void setSubmitter(SpySubmitter submitter) {
        MainSubmitter.submitter = submitter;
    }

    public synchronized static void setTracer(Tracer tracer) {
        t = tracer;
    }

    public synchronized static boolean isStreamingTracer() {
        return t != null && t.getClass() == STracer.class;
    }

    /**
     * Sets whether the calling thread counts as being inside {@link #submit}: while it does, further submissions of it
     * are ignored. Together with {@link TraceHandler#setDisabled} it makes the thread quiet while the Agent calls the
     * application. The caller restores what it gets.
     *
     * @return the value before
     */
    public static boolean setInSubmit(boolean active) {
        InSubmit flag = inSubmit.get();
        boolean before = flag.active;
        flag.active = active;
        return before;
    }

    /**
     * Creates the handler at a thread's first call, so {@link #setInSubmit} comes before it.
     *
     * @return the calling thread's handler of the current tracer, null without a tracer
     */
    public static TraceHandler currentHandler() {
        Tracer tracer = t;
        return tracer != null ? tracer.getHandler() : null;
    }
}
