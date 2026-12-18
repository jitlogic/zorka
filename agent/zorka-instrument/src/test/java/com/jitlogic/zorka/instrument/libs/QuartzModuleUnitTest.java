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
package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.common.stats.MethodCallStatistics;
import com.jitlogic.zorka.core.ZorkaCallback;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyInfo;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** The Zabbix Key {@code quartz.discovery[]} of {@code libs/quartz} lists the jobs in the Quartz statistics. */
public class QuartzModuleUnitTest {

    private static final String MBEAN = "zorka:type=ZorkaStats,name=Quartz";

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close(); // also removes the zorka:* MBeans from the shared platform MBean server
        }
    }

    private String discovery() throws Exception {
        final Object[] ret = new Object[2];
        final CountDownLatch done = new CountDownLatch(1);
        fixture.agent().getZabbixKeyDispatcher().dispatch("quartz.discovery[]", new ZorkaCallback() {
            @Override
            public void handleResult(Object rslt) {
                ret[0] = rslt;
                done.countDown();
            }

            @Override
            public void handleError(Throwable e) {
                ret[1] = e;
                done.countDown();
            }
        });
        assertTrue("no answer", done.await(5, TimeUnit.SECONDS));
        if (ret[1] != null) {
            throw new AssertionError("quartz.discovery[]: " + ret[1], (Throwable) ret[1]);
        }
        return String.valueOf(ret[0]);
    }

    @Test
    public void discoveryKeyListsJobsOfTheStatisticsMBean() throws Exception {
        // jvm registers the platform MBean server as "java", where the Module's statistics live
        fixture = InstrumentFixture.builder().modules("jvm", "libs/quartz").start();

        ZabbixKeyInfo info = fixture.agent().getZabbixKeyRegistry().lookup("quartz.discovery");
        assertNotNull("no key quartz.discovery", info);
        assertEquals("libs/quartz", info.owner());
        assertTrue(info.accepts(0));

        MethodCallStatistics jobs = fixture.agent().getMBeanServerRegistry()
            .getOrRegister("java", MBEAN, "jobs", new MethodCallStatistics(), "Jobs");
        jobs.getMethodCallStatistic("sample.Job");

        String json = discovery();
        assertTrue(json, json.contains("\"data\""));
        assertTrue(json, json.contains("\"{#JOB}\":\"sample.Job\""));
    }
}
