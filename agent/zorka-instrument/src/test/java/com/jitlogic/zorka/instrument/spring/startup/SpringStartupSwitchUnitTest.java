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
package com.jitlogic.zorka.instrument.spring.startup;

import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** When the Probe of the Optional Probe Group {@code spring.startup} is registered. */
public class SpringStartupSwitchUnitTest {

    private static boolean registered(boolean tracer, String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().modules("spring/startup").tracer(tracer);
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        try (InstrumentFixture f = b.start()) {
            return f.sdefs().containsKey("SPRING_STARTUP");
        }
    }

    @Test
    public void theGroupIsOffByDefault() {
        assertEquals(false, registered(true));
    }

    @Test
    public void optionalGroupsOnSwitchItOn() {
        assertEquals(true, registered(true, "instrument.optional", "yes"));
    }

    @Test
    public void itsOwnKeyWins() {
        assertEquals(false, registered(true, "instrument.optional", "yes", "spring.startup.instrument", "no"));
        assertEquals(true, registered(true, "spring.startup.instrument", "yes"));
    }

    @Test
    public void withoutTheTracerNothingIsRegistered() {
        assertEquals(false, registered(false, "instrument.optional", "yes"));
    }
}
