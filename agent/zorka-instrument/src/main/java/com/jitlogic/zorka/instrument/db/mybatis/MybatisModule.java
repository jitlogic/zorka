/*
 * Copyright 2012-2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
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
package com.jitlogic.zorka.instrument.db.mybatis;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.instrument.db.jdbc.JdbcModule;

/**
 * MyBatis (Module {@code db/mybatis}, Probe Group {@code mybatis}): the mapped statement id on the JDBC Spans a
 * statement runs and one call of {@code mybatis.statement.duration} per mapper call ({@link MybatisProbes}). No plugin
 * is registered; neither SQL nor parameters are read.
 */
public class MybatisModule extends AgentModule {

    public MybatisModule(ModuleContext ctx) {
        super(ctx);
        new MybatisProbes(ctx, ctx.group("mybatis")).register(ctx.require(JdbcModule.class));
    }
}
