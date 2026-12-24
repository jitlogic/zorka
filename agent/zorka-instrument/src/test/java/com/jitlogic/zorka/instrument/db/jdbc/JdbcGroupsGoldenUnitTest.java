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

import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.test.support.FixtureGolden;
import org.junit.Test;

import java.io.IOException;

/** What Module {@code jdbc} registers with and without {@code jdbc.rows}, {@code jdbc.pool} and {@code sql.params}. */
public class JdbcGroupsGoldenUnitTest {

    private static void check(String name) throws IOException {
        FixtureGolden.check("jdbc", BuiltinModules.catalog(), name, "jdbc", f -> { });
    }

    @Test
    public void defaults() throws IOException {
        check("defaults");
    }

    @Test
    public void rowsOn() throws IOException {
        check("rows-on");
    }

    @Test
    public void optionalOn() throws IOException {
        check("optional-on");
    }

    @Test
    public void optionalOnRowsOff() throws IOException {
        check("optional-on-rows-off");
    }

    @Test
    public void paramsOn() throws IOException {
        check("params-on");
    }

    @Test
    public void poolOff() throws IOException {
        check("pool-off");
    }
}
