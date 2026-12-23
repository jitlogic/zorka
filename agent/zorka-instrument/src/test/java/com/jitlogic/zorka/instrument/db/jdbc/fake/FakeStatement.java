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

/** Plain statement of the fake driver: its {@code java.sql.Statement} comes from the abstract superclass only. */
class FakeStatement extends AbstractFakeStatement {

    private int batch;
    private ResultSet current;

    FakeStatement(FakeConnection connection) {
        super(connection);
    }

    @Override
    public boolean execute(String sql) throws SQLException {
        connection.executed();
        current = connection.result();
        return true;
    }

    @Override
    public ResultSet executeQuery(String sql) throws SQLException {
        connection.executed();
        current = connection.result();
        // as HSQLDB does, by its own public method
        return getResultSet();
    }

    @Override
    public ResultSet getResultSet() {
        return current;
    }

    /** Closes its result set, as drivers do. */
    @Override
    public void close() throws SQLException {
        if (current != null) {
            current.close();
        }
    }

    @Override
    public int executeUpdate(String sql) throws SQLException {
        connection.executed();
        return FakeConnection.ROWS;
    }

    @Override
    public void addBatch(String sql) {
        batch++;
    }

    @Override
    public void clearBatch() {
        batch = 0;
    }

    @Override
    public int[] executeBatch() throws SQLException {
        connection.executed();
        int[] ret = new int[batch];
        java.util.Arrays.fill(ret, 1);
        for (int i = 0; i < batch; i++) {
            execute("a driver runs batches by its own calls");
        }
        clearBatch();
        return ret;
    }
}
