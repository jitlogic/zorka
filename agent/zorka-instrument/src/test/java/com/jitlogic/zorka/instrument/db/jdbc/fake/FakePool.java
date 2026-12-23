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

/** A pool shaped as HikariCP: one physical connection opened beforehand, a new proxy per borrow, a JDBC URL getter. */
class FakePool extends AbstractFakeDataSource {

    final FakeConnection physical;
    private final String jdbcUrl;

    /** @param knowsUrl false for a pool whose URL the agent cannot read */
    FakePool(String url, boolean knowsUrl) {
        this.physical = (FakeConnection) new FakeDriver().connect(url, new java.util.Properties());
        this.jdbcUrl = knowsUrl ? url : null;
    }

    public String getJdbcUrl() {
        return jdbcUrl;
    }

    @Override
    public Connection getConnection() {
        return new ProxyConnection(physical);
    }
}
