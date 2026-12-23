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
package com.jitlogic.zorka.instrument.db.jdbc.fake;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Properties;

import javax.sql.DataSource;

/** A data source around another one (Spring's proxies); the innermost opens a connection per call, URL unknown. */
class DelegatingDataSource extends AbstractFakeDataSource {

    /** Opens a physical connection per call, as {@code DriverManagerDataSource} without getters. */
    static class Opening extends AbstractFakeDataSource {

        private final Object[] secretly;
        FakeConnection last;

        Opening(String url) {
            this.secretly = new Object[]{url};
        }

        @Override
        public Connection getConnection() {
            last = (FakeConnection) new FakeDriver().connect((String) secretly[0], new Properties());
            return last;
        }
    }

    private final DataSource target;

    DelegatingDataSource(DataSource target) {
        this.target = target;
    }

    @Override
    public Connection getConnection() throws SQLException {
        return new ProxyConnection(target.getConnection());
    }
}
