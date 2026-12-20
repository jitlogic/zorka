package com.example.webflux;

import com.jitlogic.zorka.instrument.test.support.InjectedFault;
import io.netty.handler.codec.http.HttpHeaders;

/** Application objects that fail every access the Probes make. */
public final class Hostile {

    private Hostile() {
    }

    /** Request headers whose every read fails. */
    public static final class Headers extends HttpHeaders {
        public Headers() {
            super(null);
        }

        @Override
        public String get(CharSequence name) {
            throw new InjectedFault("Headers.get");
        }

        @Override
        public String get(String name) {
            throw new InjectedFault("Headers.get");
        }
    }

    /** A best matching pattern whose every read fails. */
    public static final class Pattern {
        public String getPatternString() {
            throw new InjectedFault("Pattern.getPatternString");
        }

        @Override
        public String toString() {
            throw new InjectedFault("Pattern.toString");
        }
    }
}
