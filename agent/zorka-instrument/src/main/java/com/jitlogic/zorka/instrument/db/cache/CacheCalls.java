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
package com.jitlogic.zorka.instrument.db.cache;

/**
 * The cache calls open on each thread, as a linked stack of frames, so that one logical call counts once: the calls a
 * cache makes on itself or on another cache from inside a call are nested and get no frame.
 *
 * <p>Every method that opens a frame returns it (null for a nested call); its Probe gives it back to {@link #exit} on
 * return and on error. The exit restores the frame's parent, so a frame left open above it is discarded too.</p>
 */
final class CacheCalls {

    enum Kind {
        /** {@code CacheAspectSupport.execute}: loader calls directly under it are Spring's own. */
        EXECUTE,
        /** {@code invokeOperation}: fresh state for the cached method. */
        BODY,
        /** A counted cache call. */
        CALL,
        /** A loader call of Spring's own: counted as a miss when the cached method ran, else as a hit. */
        LOADER,
        /** A loader call of the application: its outcome cannot be seen, so it is not counted. */
        SILENT
    }

    static final class Frame {
        private final Frame parent;
        final Kind kind;
        private boolean loaded;

        private Frame(Frame parent, Kind kind) {
            this.parent = parent;
            this.kind = kind;
        }

        /** @return true when the cached method ran inside this loader call */
        boolean loaded() {
            return loaded;
        }
    }

    private final ThreadLocal<Frame> top = new ThreadLocal<Frame>();

    /** Opens {@code CacheAspectSupport.execute}. */
    Frame execute() {
        return push(top.get(), Kind.EXECUTE);
    }

    /** Opens the cached method's body; the loader call it runs in, if any, is now loaded. */
    Frame invokeOperation() {
        Frame current = top.get();
        if (current != null && current.kind == Kind.LOADER) {
            current.loaded = true;
        }
        return push(current, Kind.BODY);
    }

    /** Opens a cache call. */
    Frame call() {
        Frame current = top.get();
        return nested(current) ? null : push(current, Kind.CALL);
    }

    /** Opens a cache call with a loader ({@code get(key, Callable)}, {@code retrieve(key, Supplier)}). */
    Frame loader() {
        Frame current = top.get();
        if (nested(current)) {
            return null;
        }
        return push(current, current != null && current.kind == Kind.EXECUTE ? Kind.LOADER : Kind.SILENT);
    }

    /** Closes a frame; does nothing for the null of a nested call. */
    void exit(Frame frame) {
        if (frame == null) {
            return;
        }
        if (frame.parent == null) {
            top.remove();
        } else {
            top.set(frame.parent);
        }
    }

    /** @return true when the thread has no open frame (for tests) */
    boolean idle() {
        boolean idle = top.get() == null;
        if (idle) {
            top.remove();
        }
        return idle;
    }

    private static boolean nested(Frame current) {
        return current != null && current.kind != Kind.EXECUTE && current.kind != Kind.BODY;
    }

    private Frame push(Frame parent, Kind kind) {
        Frame frame = new Frame(parent, kind);
        top.set(frame);
        return frame;
    }
}
