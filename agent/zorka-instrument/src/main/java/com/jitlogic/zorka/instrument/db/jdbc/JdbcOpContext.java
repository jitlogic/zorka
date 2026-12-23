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
package com.jitlogic.zorka.instrument.db.jdbc;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;

import java.util.Arrays;
import java.util.Map;

/**
 * The logical-operation context of JDBC: a stack of frames per thread. A Probe of an upper layer opens a frame with
 * attributes ({@link #begin}) and closes it ({@link #end}); every JDBC Span executed in between copies them
 * ({@link #span}). The thread's state is removed when its last frame closes.
 */
final class JdbcOpContext {

    /** Frames of a thread that store attributes and a count; deeper ones only take their place in the stack. */
    private static final int MAX_FRAMES = 16;

    private static final SpyProcessor PASS = rec -> rec;

    private static final class State {
        /** Open frames, also those beyond {@link #MAX_FRAMES}. */
        int depth;
        /** Executions run since the state was created; a frame's count is the difference since it was opened. */
        int execs;
        final Frame[] frames = new Frame[MAX_FRAMES];
    }

    private static final class Frame {
        final String[] names;
        final String[] values;
        final int execsBefore;

        Frame(String[] names, String[] values, int execsBefore) {
            this.names = names;
            this.values = values;
            this.execsBefore = execsBefore;
        }
    }

    private final Tracer tracer;
    private final boolean active;

    /** Not static, so that a reloaded Module starts clean. */
    private final ThreadLocal<State> states = new ThreadLocal<State>();

    /** @param active false when no Span can copy a frame: {@link #begin} and {@link #end} then do nothing */
    JdbcOpContext(Tracer tracer, boolean active) {
        this.tracer = tracer;
        this.active = active;
    }

    /** @return see {@link JdbcModule#opBegin} */
    SpyProcessor begin(String... attrField) {
        if (attrField.length % 2 != 0 || Arrays.asList(attrField).contains(null)) {
            throw new IllegalArgumentException("opBegin takes pairs of attribute name and record field: "
                + Arrays.toString(attrField));
        }
        if (!active) {
            return PASS;
        }
        final String[] names = new String[attrField.length / 2];
        final String[] fields = new String[names.length];
        for (int i = 0; i < names.length; i++) {
            names[i] = attrField[2 * i];
            fields[i] = attrField[2 * i + 1];
        }
        return rec -> open(rec, names, fields);
    }

    /** @return see {@link JdbcModule#opEnd} */
    SpyProcessor end() {
        return active ? this::close : PASS;
    }

    /** @return the processor for the Span ENTER list */
    SpyProcessor span() {
        return this::copy;
    }

    /** @return open frames of this thread; 0 when it has no state (a state left without a frame counts as -1) */
    int depth() {
        State s = states.get();
        if (s == null) {
            return 0;
        }
        return s.depth > 0 ? s.depth : -1;
    }

    private Map<String, Object> open(Map<String, Object> rec, String[] names, String[] fields) {
        // the values first: a toString of the application may run JDBC calls or opening Probes itself
        String[] values = new String[fields.length];
        for (int i = 0; i < fields.length; i++) {
            values[i] = text(rec.get(fields[i]));
        }
        State s = states.get();
        if (s == null) {
            s = new State();
            states.set(s);
        }
        rec.put(JdbcModule.OP_TOKEN, s.depth);
        if (s.depth < MAX_FRAMES) {
            s.frames[s.depth] = new Frame(names, values, s.execs);
        }
        s.depth++;
        return rec;
    }

    /** @return {@code String.valueOf} of a field value; null for none and for one that cannot say */
    private static String text(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return String.valueOf(value);
        } catch (Throwable e) {
            return null;
        }
    }

    /** A token that cannot be paired with a frame drops the thread's state, so that nothing stays behind. */
    private Map<String, Object> close(Map<String, Object> rec) {
        Object token = rec.get(JdbcModule.OP_TOKEN);
        State s = token != null ? states.get() : null;
        if (s == null) {
            return rec;
        }
        int depth = token instanceof Integer ? (Integer) token : -1;
        if (depth < 0 || depth >= s.depth) {
            states.remove();
            return rec;
        }
        if (depth < MAX_FRAMES) {
            rec.put(JdbcModule.OP_EXECS, s.execs - s.frames[depth].execsBefore);
        }
        for (int i = depth; i < Math.min(s.depth, MAX_FRAMES); i++) {
            s.frames[i] = null;
        }
        s.depth = depth;
        if (depth == 0) {
            states.remove();
        }
        return rec;
    }

    /** Frames from outer to inner: both tracers keep the last write of a name, so the inner frame wins. */
    private Map<String, Object> copy(Map<String, Object> rec) {
        State s = states.get();
        if (s == null) {
            return rec;
        }
        if (!Boolean.TRUE.equals(rec.get("JDBC_TX"))) {
            s.execs++; // before the attributes, so that a failing one loses no count
        }
        for (int i = 0; i < Math.min(s.depth, MAX_FRAMES); i++) {
            Frame f = s.frames[i];
            for (int j = 0; j < f.names.length; j++) {
                if (f.values[j] != null) {
                    tracer.newAttr(f.names[j], f.values[j]);
                }
            }
        }
        return rec;
    }
}
