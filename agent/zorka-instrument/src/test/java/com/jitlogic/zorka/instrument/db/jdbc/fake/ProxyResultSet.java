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

/** A pool's result set: delegates. */
class ProxyResultSet extends AbstractFakeResultSet {

    private final ResultSet delegate;

    ProxyResultSet(ResultSet delegate) {
        this.delegate = delegate;
    }

    /** @return a wrapper of the driver's result set, or null for none */
    static ResultSet of(ResultSet delegate) {
        return delegate != null ? new ProxyResultSet(delegate) : null;
    }

    @Override
    public boolean next() throws SQLException {
        return delegate.next();
    }

    @Override
    public void close() throws SQLException {
        delegate.close();
    }
}
