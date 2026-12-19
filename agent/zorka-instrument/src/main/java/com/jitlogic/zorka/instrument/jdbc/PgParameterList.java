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

package com.jitlogic.zorka.instrument.jdbc;

/**
 * The part of pgjdbc's {@code org.postgresql.core.ParameterList} that {@link PgsqlModule} reads, for {@code Dyn.as}.
 * Public, because the glue the agent generates cannot implement a non-public interface.
 */
public interface PgParameterList {

    /** @return number of parameters of the statement */
    int getParameterCount();

    /**
     * @param index                    parameter index, from 1
     * @param standardConformingStrings how to quote string values
     * @return the parameter's value as SQL text
     */
    String toString(int index, boolean standardConformingStrings);
}
