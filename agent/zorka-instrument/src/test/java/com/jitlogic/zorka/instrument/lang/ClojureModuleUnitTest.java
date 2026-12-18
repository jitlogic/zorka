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
package com.jitlogic.zorka.instrument.lang;

import com.jitlogic.zorka.core.spy.SpyMatcher;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** {@code lang/clojure} excludes Clojure and Hiccup classes from tracing, and only when the tracer is on. */
public class ClojureModuleUnitTest {

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    /** @param pattern class pattern as {@code SpyMatcher.toString()} renders it ({@code clojure.**} is {@code clojure.*}) */
    private int excludes(String pattern) {
        int n = 0;
        for (SpyMatcher m : fixture.tracerMatchers()) {
            if (m.hasFlags(SpyMatcher.EXCLUDE_MATCH) && m.toString().contains(": " + pattern + "/")) {
                n++;
            }
        }
        return n;
    }

    @Test
    public void tracerOnExcludesClojureAndHiccup() {
        fixture = InstrumentFixture.builder().tracer(true).modules("lang/clojure").start();
        assertEquals(1, excludes("clojure.*"));
        assertEquals(1, excludes("hiccup.*"));
    }

    @Test
    public void tracerOffExcludesNothing() {
        fixture = InstrumentFixture.builder().tracer(false).modules("lang/clojure").start();
        assertEquals(0, excludes("clojure.*"));
        assertEquals(0, excludes("hiccup.*"));
    }
}
