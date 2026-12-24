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
package com.jitlogic.zorka.instrument.spring.lifecycle;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Liveness and readiness, from the events Boot's availability bean receives. */
public class SpringLifecycleAvailabilityUnitTest extends SpringLifecycleTestBase {

    private static final String AVAILABILITY = "spring_application_availability";
    private static final String LIVENESS = "spring_availability_type=\"liveness\"";
    private static final String READINESS = "spring_availability_type=\"readiness\"";

    private void publish(String type, String value) {
        assertEquals(value, call("publish", type, value));
    }

    @Test
    public void eachStateSetsTheSeriesOfItsType() {
        start();
        publish("liveness", "CORRECT");
        assertEquals(1.0, value(AVAILABILITY, LIVENESS), 0);
        assertNull(value(AVAILABILITY, READINESS));

        publish("readiness", "ACCEPTING_TRAFFIC");
        assertEquals(1.0, value(AVAILABILITY, READINESS), 0);

        publish("liveness", "BROKEN");
        assertEquals(0.0, value(AVAILABILITY, LIVENESS), 0);
        assertEquals(1.0, value(AVAILABILITY, READINESS), 0);

        // the key before the scrape, which runs a collection cycle: it follows without one
        publish("readiness", "REFUSING_TRAFFIC");
        assertEquals(0.0, f.zabbix("spring.application.availability.value[readiness]"));
        assertEquals(0.0, value(AVAILABILITY, READINESS), 0);

        publish("readiness", "ACCEPTING_TRAFFIC");
        assertEquals(1.0, f.zabbix("spring.application.availability.value[readiness]"));
        assertEquals(1.0, value(AVAILABILITY, READINESS), 0);
        String discovery = String.valueOf(f.zabbix("spring.application.availability.discovery"));
        assertTrue(discovery, discovery.contains("{#TYPE}") && discovery.contains("\"liveness\"")
            && discovery.contains("\"readiness\""));
    }

    @Test
    public void aStateOfTheApplicationIsIgnored() {
        start();
        publish("cache", "CORRECT");

        assertTrue(series(AVAILABILITY).toString(), series(AVAILABILITY).isEmpty());
    }
}
