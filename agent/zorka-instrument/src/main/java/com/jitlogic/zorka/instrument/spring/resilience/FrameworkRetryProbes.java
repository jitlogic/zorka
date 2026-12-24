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
package com.jitlogic.zorka.instrument.spring.resilience;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;

/**
 * The Probes of the retry of Spring Framework 7 ({@code @Retryable} and {@code RetryTemplate} of
 * {@code spring-core}). {@code FW_RETRY_EXECUTE} is one operation; {@code FW_RETRY_COUNT} counts its retries, which
 * the template's private retry state is told about before each one. The two meet in a per-thread stack of counts, one
 * slot per nested {@code execute}: operations deeper than the stack are not recorded.
 */
final class FrameworkRetryProbes {

    private static final String TEMPLATE = "org.springframework.core.retry.RetryTemplate";

    private static final int SLOTS = 16;

    private static final String RETRYABLE = "FW_RETRYABLE";
    private static final String DEPTH = "FW_DEPTH";

    /** The {@code execute} calls active on a thread; no application object. */
    private static final class Frames {
        private final int[] retries = new int[SLOTS];
        private int depth;
    }

    private final Spy spy;
    private final Dyn dyn;
    /** Not static, so that a reloaded Module starts clean. Empty between operations. */
    private final ThreadLocal<Frames> frames = new ThreadLocal<Frames>();

    FrameworkRetryProbes(ModuleContext ctx) {
        this.spy = ctx.spy();
        this.dyn = ctx.dyn();
    }

    void register(ProbeGroup group, RetryRecorder recorder) {
        group.add(
            spy.instrument("FW_RETRY_EXECUTE")
                .onEnter(spy.fetchArg(RETRYABLE, 1), push())
                .onReturn(pop(RetryRecorder.SUCCESS), name(), recorder.record())
                .onError(pop(RetryRecorder.EXHAUSTED), name(), recorder.record())
                .include(spy.byMethod(Spy.AC_PUBLIC, TEMPLATE, "execute", null,
                    "org.springframework.core.retry.Retryable", Spy.SM_NOARGS)),
            spy.instrument("FW_RETRY_COUNT")
                .onEnter(count())
                .include(spy.byMethod(0, TEMPLATE + "$MutableRetryState", "increaseRetryCount", "void",
                    Spy.SM_NOARGS)));
    }

    /** @return true when no operation of this thread holds a frame */
    boolean idle() {
        return frames.get() == null;
    }

    private SpyProcessor push() {
        return rec -> {
            Frames stack = frames.get();
            if (stack == null) {
                stack = new Frames();
                frames.set(stack);
            }
            rec.put(DEPTH, stack.depth);
            if (stack.depth < SLOTS) {
                stack.retries[stack.depth] = 0;
            }
            stack.depth++;
            return rec;
        };
    }

    private SpyProcessor count() {
        return rec -> {
            Frames stack = frames.get();
            if (stack != null && stack.depth > 0 && stack.depth <= SLOTS) {
                stack.retries[stack.depth - 1]++;
            }
            return rec;
        };
    }

    /**
     * Takes back the frame of this call, and with it any a deeper call left, then puts the operation's attempts and
     * outcome into the record. Does nothing when the call pushed none.
     */
    private SpyProcessor pop(String outcome) {
        return rec -> {
            Object depth = rec.get(DEPTH);
            Frames stack = frames.get();
            if (!(depth instanceof Integer) || stack == null) {
                return rec;
            }
            int slot = (Integer) depth;
            stack.depth = slot;
            if (slot == 0) {
                frames.remove();
            }
            if (slot < SLOTS) {
                rec.put(RetryRecorder.F_SYSTEM, RetryRecorder.SPRING_FRAMEWORK);
                // the first attempt is no retry
                rec.put(RetryRecorder.F_ATTEMPTS, stack.retries[slot] + 1);
                rec.put(RetryRecorder.F_OUTCOME, outcome);
            }
            return rec;
        };
    }

    private SpyProcessor name() {
        return rec -> {
            Object retryable = rec.get(RETRYABLE);
            // no name for a call that is not recorded
            if (retryable != null && rec.containsKey(RetryRecorder.F_SYSTEM)) {
                Object name = dyn.call(retryable, "getName");
                String simple = name instanceof String ? ResilienceNames.simple((String) name) : null;
                rec.put(RetryRecorder.F_NAME, simple != null && !simple.isEmpty() ? simple : "unnamed");
            }
            return rec;
        };
    }
}
