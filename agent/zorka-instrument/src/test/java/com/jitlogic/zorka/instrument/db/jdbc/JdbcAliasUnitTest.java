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

import org.slf4j.impl.ZorkaLogLevel;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.LogCapture;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Configurations written for the retired Modules {@code sql} and {@code jdbc/*}. */
public class JdbcAliasUnitTest {

    private static final List<String> OLD_IDS = Arrays.asList("sql", "jdbc/db2", "jdbc/h2", "jdbc/jtds", "jdbc/mssql",
        "jdbc/mysql", "jdbc/oracle", "jdbc/pgsql", "jdbc/wasjdbc");

    private static int warnings(LogCapture log, String text) {
        int n = 0;
        for (String l : log.lines(ZorkaLogLevel.WARN)) {
            n += l.contains(text) ? 1 : 0;
        }
        return n;
    }

    @Test
    public void everyOldIdCreatesJdbcWithOneWarning() {
        for (String id : OLD_IDS) {
            try (LogCapture log = LogCapture.start();
                 InstrumentFixture f = InstrumentFixture.builder().modules(id).start()) {
                assertTrue(id + " " + f.createdModules(), f.createdModules().contains("jdbc"));
                assertFalse(id, f.createdModules().contains(id));
                assertEquals(id, 1, warnings(log, "Module id '" + id + "' is obsolete"));
                assertEquals(id, 0, f.configErrors());
            }
        }
    }

    @Test
    public void twoOldIdsWarnOncePerIdAndKey() {
        try (LogCapture log = LogCapture.start();
             InstrumentFixture f = InstrumentFixture.builder().modules("jdbc/h2", "jdbc/pgsql").prop("sql.stats", "yes")
                 .prop("sql.stats.mbean", "x").prop("sql.trace", "yes").prop("sql.trace.time", "1").start()) {
            assertEquals(1, warnings(log, "Module id 'jdbc/h2' is obsolete"));
            assertEquals(1, warnings(log, "Module id 'jdbc/pgsql' is obsolete"));
            for (String key : Arrays.asList("sql.stats", "sql.stats.mbean", "sql.trace", "sql.trace.time")) {
                assertEquals(key, 1, warnings(log, "'" + key + "' is obsolete"));
            }
            assertTrue(f.sdefs().containsKey("JDBC_EXEC"));
        }
    }
}
