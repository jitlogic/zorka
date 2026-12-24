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
package com.jitlogic.zorka.instrument.db.r2dbc;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;

import java.util.Collection;
import java.util.Map;

import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.INTERNAL;
import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.step;
import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.when;

/**
 * oracle-r2dbc 1.0.0 to 1.3.0: the driver runs a statement through a JDBC statement, which is the key of the
 * {@code db} Async Span. It begins when the driver executes it and ends when the driver closes it. An error is the
 * exception the driver made a result of on the closing thread, since the statement itself has none.
 *
 * <p>No method of the driver is called for a cancel: the Span ends as complete at the close, or expires.</p>
 */
final class OracleProbes {

    private static final String PKG = "oracle.r2dbc.impl.";
    private static final String CONNECTION = PKG + "OracleConnectionImpl";
    private static final String WRAPPER = "oracle.jdbc.driver.Oracle";
    /** What {@code validate} sends. */
    private static final String VALIDATION = "SELECT 1 FROM sys.dual";

    private static final String THIS = "THIS";
    private static final String REQUEST = "REQUEST";
    private static final String CAUSE = "CAUSE";

    private final Spy spy;
    private final Dyn dyn;
    private final ProbeGroup group;
    private final R2dbcSpans spans;

    OracleProbes(ModuleContext ctx, ProbeGroup group, R2dbcSpans spans) {
        this.spy = ctx.spy();
        this.dyn = ctx.dyn();
        this.group = group;
        this.spans = spans;
    }

    void register() {
        spans.driver(new R2dbcDriver(CONNECTION, "oracle") {
            @Override
            void connection(Object connection, Map<String, Object> attrs) {
            }

            @Override
            void executing(Object statement, R2dbcSpans.Execution execution) {
                if (execution.isBatch()) { // made of statements the application never sees
                    for (Object each : dyn.each(dyn.field(statement, "statements"))) {
                        Object sql = dyn.field(each, "sql");
                        if (sql instanceof String) {
                            spans.assembled(each, (String) sql);
                        }
                    }
                    return;
                }
                Object added = dyn.field(statement, "batch"); // bindings before the current one
                if (added instanceof Collection && !((Collection<?>) added).isEmpty()) {
                    execution.bindings(((Collection<?>) added).size() + 1);
                }
                spans.assembled(statement);
            }
        });
        ownStatements();
        beginAndEnd();
    }

    /** What the driver asks the server for itself, through its own {@code createStatement}. */
    private void ownStatements() {
        group.add(spy.instrument("R2DBC_ORACLE_INTERNAL")
            .onEnter(step(rec -> spans.enter(rec, INTERNAL, Boolean.TRUE)))
            .onReturn(spans.leave(INTERNAL))
            .onError(spans.leave(INTERNAL))
            .include(
                spy.byMethod(0, CONNECTION, "beginTransaction", null, "io.r2dbc.spi.TransactionDefinition",
                    Spy.SM_NOARGS),
                spy.byMethod(0, CONNECTION, "~createSavepoint|rollbackTransactionToSavepoint|"
                    + "setTransactionIsolationLevel", null)));
    }

    private void beginAndEnd() {
        group.add(
            spy.instrument("R2DBC_ORACLE_BEGIN")
                .onEnter(spy.fetchArg(THIS, 0), when(this::execute), spans.begin(),
                    step(rec -> spans.opened(rec.get(REQUEST))))
                .include(spy.byMethod(0, PKG + "OracleStatementImpl$JdbcStatement", "execute", null,
                    Spy.SM_NOARGS)),

            // every JDBC statement of the application closes here as well: the first check has to be cheap
            spy.instrument("R2DBC_ORACLE_CLOSE")
                .onEnter(spy.fetchArg(THIS, 0), when(rec ->
                    spans.link(rec.get(THIS)) != null && closed(rec)), spans.end())
                .include(
                    spy.byMethod(0, WRAPPER + "PreparedStatementWrapper", "close", "void", Spy.SM_NOARGS),
                    spy.byMethod(0, WRAPPER + "CallableStatementWrapper", "close", "void", Spy.SM_NOARGS)),

            spy.instrument("R2DBC_ORACLE_ERROR")
                .onReturn(spy.fetchArg(CAUSE, 1), step(rec -> spans.frame().pending = rec.get(CAUSE)))
                .include(spy.byMethod(0, PKG + "OracleResultImpl$ErrorResult", "<init>", null,
                    "io.r2dbc.spi.R2dbcException", Spy.SM_NOARGS)));
    }

    private boolean execute(Map<String, Object> rec) {
        Object statement = dyn.field(rec.get(THIS), "this$0");
        if (VALIDATION.equals(dyn.field(statement, "sql"))) {
            return false;
        }
        Object jdbc = dyn.field(rec.get(THIS), "preparedStatement");
        spans.frame().pending = null; // an error left by a statement that is gone
        rec.put(REQUEST, jdbc);
        return spans.request(rec, jdbc, spans.execution(statement));
    }

    private boolean closed(Map<String, Object> rec) {
        Object jdbc = rec.get(THIS);
        R2dbcSpans.Frame frame = spans.frame();
        Object cause = frame.pending;
        frame.pending = null; // taken or not: it is not for a later statement
        if (cause instanceof Throwable) {
            Object sql = dyn.call(cause, "getSql");
            if (sql == null || spans.sends(jdbc, sql.toString())) {
                return spans.failed(rec, jdbc, dyn.call(cause, "getSqlState"));
            }
        }
        return spans.completed(rec, jdbc);
    }
}
