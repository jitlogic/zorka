package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.DynView;
import com.jitlogic.zorka.api.ModuleLog;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** The cap of the session gauge's tracking, on {@link WebSocketSessions} directly (100,000 objects). */
public class WebSocketSessionsUnitTest {

    private final List<String> warnings = new ArrayList<String>();

    private final ModuleLog log = new ModuleLog() {
        @Override
        public boolean isDebugEnabled() {
            return false;
        }

        @Override
        public void debug(String message, Object... args) {
        }

        @Override
        public void info(String message, Object... args) {
        }

        @Override
        public void warn(String message, Object... args) {
            warnings.add(message);
        }

        @Override
        public void error(String message, Object... args) {
        }
    };

    /** Every object is an open session. */
    private final Dyn open = new Dyn() {
        @Override
        public Object call(Object obj, String name, Object... args) {
            return "isOpen".equals(name) ? Boolean.TRUE : null;
        }

        @Override
        public Object callOrThrow(Object obj, String name, Object... args) {
            return call(obj, name, args);
        }

        @Override
        public Object field(Object obj, String name) {
            return null;
        }

        @Override
        public Object get(Object obj, String... path) {
            return null;
        }

        @Override
        public Iterable<Object> each(Object obj) {
            return Collections.emptyList();
        }

        @Override
        public <T> T as(Class<T> iface, Object obj) {
            return null;
        }

        @Override
        public <T> DynView<T> view(Class<T> iface) {
            return obj -> null;
        }

        @Override
        public DynView<Object> fieldView(String name) {
            return obj -> null;
        }

        @Override
        public DynView<Object> pathView(String... path) {
            return obj -> null;
        }
    };

    @Test
    public void sessionsBeyondTheCapAreNotCountedWithOneWarning() {
        WebSocketSessions s = new WebSocketSessions(open, log);
        List<Object> sessions = new ArrayList<Object>();
        for (int i = 0; i < WebSocketSessions.MAX + 2; i++) {
            Object o = new Object();
            sessions.add(o);
            s.track(o);
        }

        assertEquals(100000, WebSocketSessions.MAX);
        assertEquals(100000, s.count());
        assertEquals(warnings.toString(), 1, warnings.size());
        assertTrue(warnings.get(0), warnings.get(0).contains("100000"));
        assertEquals(sessions.size(), WebSocketSessions.MAX + 2);
    }

    @Test
    public void nullAndHostileSessionsAreDropped() {
        Dyn hostile = new Dyn() {
            @Override
            public Object call(Object obj, String name, Object... args) {
                return null;
            }

            @Override
            public Object callOrThrow(Object obj, String name, Object... args) {
                return null;
            }

            @Override
            public Object field(Object obj, String name) {
                return null;
            }

            @Override
            public Object get(Object obj, String... path) {
                return null;
            }

            @Override
            public Iterable<Object> each(Object obj) {
                return Collections.emptyList();
            }

            @Override
            public <T> T as(Class<T> iface, Object obj) {
                return null;
            }

            @Override
            public <T> DynView<T> view(Class<T> iface) {
                return obj -> null;
            }

            @Override
            public DynView<Object> fieldView(String name) {
                return obj -> null;
            }

            @Override
            public DynView<Object> pathView(String... path) {
                return obj -> null;
            }
        };
        WebSocketSessions s = new WebSocketSessions(hostile, log);
        Object o = new Object();
        s.track(null);
        s.track(o);

        assertEquals(0, s.count());
        assertEquals(0, s.count());
    }
}
