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

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.db.jdbc.JdbcModule;

/**
 * The Probe of MyBatis's {@code Executor} (MyBatis 3.5): every {@code query}, {@code queryCursor} and {@code update}
 * is a logical operation of JDBC with the attribute {@code mybatis.statement.id}, and one call of the statement's
 * metric.
 *
 * <p>One mapper call passes several executors (plugin proxies, {@code CachingExecutor}, the 4-argument {@code query}
 * of {@code BaseExecutor} calling the 6-argument one); the guard keeps the outermost. A statement run inside another
 * one ({@code selectKey}, except after a batch flushed by {@code flushStatements} or commit, where it is a call of its
 * own; an eager nested select) is such an inner call too; a lazily loaded nested select is a call of its own. The
 * batches of {@code BatchExecutor} that {@code flushStatements} or commit flush are outside any operation; those that
 * a following {@code query} or {@code queryCursor} of the session flushes are part of it.</p>
 *
 * <p>Record fields: {@code STATEMENT} (the mapped statement), {@code STATEMENT_ID}.</p>
 */
final class MybatisProbes {

    private static final String EXECUTOR = "org.apache.ibatis.executor.Executor";
    private static final String MAPPED_STATEMENT = "org.apache.ibatis.mapping.MappedStatement";
    private static final String ROW_BOUNDS = "org.apache.ibatis.session.RowBounds";
    private static final String RESULT_HANDLER = "org.apache.ibatis.session.ResultHandler";
    private static final String OBJECT = "java.lang.Object";

    private static final String ATTRIBUTE = "mybatis.statement.id";
    private static final String STATEMENT = "STATEMENT";
    private static final String STATEMENT_ID = "STATEMENT_ID";
    private static final String ERR = "ERR";

    private final Spy spy;
    private final Dyn dyn;
    private final ProbeGroup group;
    private final CallMetric duration;

    MybatisProbes(ModuleContext ctx, ProbeGroup group) {
        this.spy = ctx.spy();
        this.dyn = ctx.dyn();
        this.group = group;
        this.duration = group.metrics().call("mybatis.statement.duration", "s", "mybatis.statement", ATTRIBUTE);
    }

    void register(JdbcModule jdbc) {
        group.add(spy.instrument("MYBATIS_EXECUTOR")
            .guard("mybatis")
            .onEnter(spy.fetchArg(STATEMENT, 1), statementId(), jdbc.opBegin(ATTRIBUTE, STATEMENT_ID))
            .onReturn(jdbc.opEnd())
            .onError(spy.fetchError(ERR), jdbc.opEnd(), spy.format(Spy.ERROR_TYPE, "${ERR.class.name}"))
            .onSubmit(spy.callStats(duration, "T", STATEMENT_ID))
            .include(
                executor("update", MAPPED_STATEMENT, OBJECT),
                executor("query", MAPPED_STATEMENT, OBJECT, ROW_BOUNDS, RESULT_HANDLER),
                executor("query", MAPPED_STATEMENT, OBJECT, ROW_BOUNDS, RESULT_HANDLER,
                    "org.apache.ibatis.cache.CacheKey", "org.apache.ibatis.mapping.BoundSql"),
                executor("queryCursor", MAPPED_STATEMENT, OBJECT, ROW_BOUNDS)));
    }

    /** The public methods of that name and exactly these argument types in every implementation of the executor. */
    private SpyMatcher executor(String method, String... argTypes) {
        String[] exactly = new String[argTypes.length + 1];
        System.arraycopy(argTypes, 0, exactly, 0, argTypes.length);
        exactly[argTypes.length] = Spy.SM_NOARGS;
        return spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, EXECUTOR, method, null, exactly);
    }

    /** The statement's id; the field is always set, as the metric needs it, and null when there is no id. */
    private SpyProcessor statementId() {
        return rec -> {
            Object id = dyn.call(rec.get(STATEMENT), "getId");
            rec.put(STATEMENT_ID, id instanceof String ? id : null);
            return rec;
        };
    }
}
