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

import java.sql.ResultSet;
import java.sql.SQLException;

/** Prepared and callable statement of the fake driver, a {@code java.sql.Statement} through a driver interface only. */
class FakePreparedStatement extends StatementStub implements DriverStatement {

    private final FakeConnection connection;
    private int batch;

    FakePreparedStatement(FakeConnection connection) {
        this.connection = connection;
    }

    @Override
    public java.sql.Connection getConnection() {
        return connection;
    }

    @Override
    public boolean executeWithFlags(int flags) throws SQLException {
        connection.executed();
        return true;
    }

    @Override
    public boolean execute() throws SQLException {
        return executeWithFlags(0);
    }

    @Override
    public ResultSet executeQuery() throws SQLException {
        executeWithFlags(1);
        return null;
    }

    @Override
    public int executeUpdate() throws SQLException {
        executeWithFlags(2);
        return FakeConnection.ROWS;
    }

    @Override
    public long executeLargeUpdate() throws SQLException {
        return executeUpdate() + FakeConnection.LARGE;
    }

    @Override
    public void addBatch() {
        batch++;
    }

    @Override
    public void clearBatch() {
        batch = 0;
    }

    @Override
    public int[] executeBatch() throws SQLException {
        int[] ret = new int[batch];
        for (int i = 0; i < batch; i++) {
            ret[i] = executeUpdate();
        }
        batch = 0;
        return ret;
    }

    @Override
    public String toString() {
        throw new AssertionError("toString() of a statement may show bind values");
    }
}
