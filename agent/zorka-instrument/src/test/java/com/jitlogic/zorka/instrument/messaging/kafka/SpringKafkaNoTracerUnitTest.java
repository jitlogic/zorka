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
package com.jitlogic.zorka.instrument.messaging.kafka;

import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.Test;

import java.util.Collections;
import java.util.TreeMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** The spring-kafka Probes with {@code tracer = no}: no Spans, the metrics and the attempts as always. */
public class SpringKafkaNoTracerUnitTest extends SpringKafkaTestBase {

    @Override
    protected InstrumentFixture.Builder fixture() {
        return super.fixture().tracer(false).dtrace(false);
    }

    @Test
    public void aListenerWithoutTheTracerOnlyCountsMetrics() {
        spring("deliver", "failures", 1);

        assertTrue(spans("process").isEmpty());
        assertEquals(Collections.singletonMap("[orders, billing, " + BOOM + "]", 1L), series(FAILED));
        Map<String, Long> process = new TreeMap<String, Long>();
        process.put("[kafka, process, orders, billing]", 1L);
        process.put("[kafka, process, orders, billing] " + BOOM, 1L);
        assertEquals(process, series(PROCESS));
    }
}
