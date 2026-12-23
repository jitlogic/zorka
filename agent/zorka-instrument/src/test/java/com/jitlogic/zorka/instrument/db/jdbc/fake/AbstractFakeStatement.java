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

/** The one class of the driver's plain statement that names {@code java.sql.Statement}; it declares no execution. */
abstract class AbstractFakeStatement extends StatementStub implements java.sql.Statement {

    final FakeConnection connection;

    AbstractFakeStatement(FakeConnection connection) {
        this.connection = connection;
    }

    @Override
    public java.sql.Connection getConnection() {
        return connection;
    }

    @Override
    public String toString() {
        throw new AssertionError("toString() of a statement may show bind values");
    }
}
