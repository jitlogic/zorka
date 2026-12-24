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
import com.jitlogic.zorka.instrument.TypeCheck;

import java.util.Collection;
import java.util.Map;

import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.SCOPE;
import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.step;
import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.when;

/**
 * r2dbc-mysql 1.0.6 to 1.4.3: a request is an exchangeable, given to {@code ReactorNettyClient#exchange} when a
 * publisher of the driver is subscribed to; it is the key of the {@code db} Async Span. Its SQL finds the execution
 * among the latest of the client ({@link R2dbcSpans#recent}).
 *
 * <p>End: when a response is over, the driver calls {@code dispose()} of the exchangeable and then
 * {@code RequestQueue#run()}; on a cancel, {@code dispose()} and then {@code cancel()} of the subscriber that goes on
 * reading. A request still waiting for its turn ends in {@code RequestTask#cancel0()}. An end while
 * {@code drainError} or {@code RequestTask#cancel(Throwable)} runs is an error with that exception. A
 * {@code message.server.ErrorMessage} ends it with the SQLSTATE.</p>
 *
 * <p>1.0.6 sends a statement without parameters, and a batch of one, through a handler: no object to end, no Span.</p>
 */
final class MysqlProbes {

    private static final String PKG = "io.asyncer.r2dbc.mysql.";
    private static final String CLIENT_CLASS = PKG + "client.ReactorNettyClient";
    private static final String TASK_CLASS = PKG + "client.RequestTask";

    private static final String THIS = "THIS";
    private static final String EXCHANGEABLE = "EXCHANGEABLE";
    private static final String CAUSE = "CAUSE";
    private static final String MESSAGE = "MESSAGE";

    private static final TypeCheck ERROR_MESSAGE = TypeCheck.of(PKG + "message.server.ErrorMessage");
    /** The batch sent statement by statement: it has no SQL when it is given to the client. */
    private static final TypeCheck MULTI_QUERY = TypeCheck.of(PKG + "MultiQueryExchangeable");

    private final Spy spy;
    private final Dyn dyn;
    private final ProbeGroup group;
    private final R2dbcSpans spans;

    MysqlProbes(ModuleContext ctx, ProbeGroup group, R2dbcSpans spans) {
        this.spy = ctx.spy();
        this.dyn = ctx.dyn();
        this.group = group;
        this.spans = spans;
    }

    void register() {
        spans.driver(driver(PKG + "MySqlConnection")); // 1.0.6
        spans.driver(driver(PKG + "MySqlSimpleConnection"));
        begin();
        end();
        errors();
    }

    /** No path leads from the Connection to the database, host or port. */
    private R2dbcDriver driver(String connectionClass) {
        return new R2dbcDriver(connectionClass, "mysql") {
            @Override
            void connection(Object connection, Map<String, Object> attrs) {
            }

            @Override
            void executing(Object statement, R2dbcSpans.Execution execution) {
                // add() after the last binding makes no binding
                Object bindings = execution.isBatch() ? null : dyn.get(statement, "bindings", "bindings");
                if (bindings instanceof Collection) {
                    execution.bindings(((Collection<?>) bindings).size());
                }
                spans.keepRecent(dyn.field(statement, "client"), execution);
            }
        };
    }

    private void begin() {
        group.add(spy.instrument("R2DBC_MYSQL_BEGIN")
            .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(EXCHANGEABLE, 1), when(this::exchange), spans.begin(),
                step(rec -> spans.opened(rec.get(EXCHANGEABLE))))
            .include(spy.byMethod(0, CLIENT_CLASS, "exchange", null, PKG + "client.FluxExchangeable")));
    }

    private void end() {
        group.add(
            spy.instrument("R2DBC_MYSQL_DISPOSE")
                .onEnter(spy.fetchArg(THIS, 0), step(rec -> {
                    if (spans.link(rec.get(THIS)) != null) {
                        spans.frame().pending = rec.get(THIS);
                    }
                }))
                .include(
                    spy.byMethod(0, PKG + "SimpleQueryExchangeable", "dispose", "void", Spy.SM_NOARGS),
                    spy.byMethod(0, PKG + "TextQueryExchangeable", "dispose", "void", Spy.SM_NOARGS),
                    spy.byMethod(0, PKG + "MultiQueryExchangeable", "dispose", "void", Spy.SM_NOARGS),
                    spy.byMethod(0, PKG + "PrepareExchangeable", "dispose", "void", Spy.SM_NOARGS)),

            spy.instrument("R2DBC_MYSQL_COMPLETE")
                .onEnter(when(this::responseOver), spans.end())
                .include(spy.byMethod(0, PKG + "client.RequestQueue", "run", "void", Spy.SM_NOARGS)),

            spy.instrument("R2DBC_MYSQL_CANCEL")
                .onEnter(when(rec -> spans.cancelled(rec, disposed())), spans.end())
                .include(spy.byMethod(0, PKG + "internal.util.DiscardOnCancelSubscriber", "cancel", "void",
                    Spy.SM_NOARGS)),

            // the DisposableFlux of the task holds the exchangeable; a message of the other way holds nothing
            spy.instrument("R2DBC_MYSQL_CANCEL_QUEUED")
                .onEnter(spy.fetchArg(THIS, 0), when(rec -> {
                    Object key = dyn.get(rec.get(THIS), "disposable", "messages");
                    Object cause = spans.frame().scope;
                    return cause instanceof Throwable ? spans.failed(rec, key, cause) : spans.cancelled(rec, key);
                }), spans.end())
                .include(spy.byMethod(0, TASK_CLASS, "cancel0", "void", Spy.SM_NOARGS)));
    }

    private void errors() {
        group.add(
            spy.instrument("R2DBC_MYSQL_LOST")
                .onEnter(spy.fetchArg(CAUSE, 1), step(rec -> spans.enter(rec, SCOPE, rec.get(CAUSE))))
                .onReturn(spans.leave(SCOPE))
                .onError(spans.leave(SCOPE))
                .include(
                    spy.byMethod(0, CLIENT_CLASS, "drainError", "void", "io.r2dbc.spi.R2dbcException",
                        Spy.SM_NOARGS),
                    spy.byMethod(0, TASK_CLASS, "cancel", "void", "Throwable", Spy.SM_NOARGS)),

            // called for every message, so for every row: the first check has to be cheap
            spy.instrument("R2DBC_MYSQL_ERROR")
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(MESSAGE, 1), when(rec ->
                    ERROR_MESSAGE.is(rec.get(MESSAGE))
                        && spans.failed(rec, rec.get(THIS), dyn.call(rec.get(MESSAGE), "getSqlState"))), spans.end())
                .include(
                    spy.byMethod(0, PKG + "BaseFluxExchangeable", "accept", "void",
                        PKG + "message.server.ServerMessage", "reactor.core.publisher.SynchronousSink",
                        Spy.SM_NOARGS),
                    spy.byMethod(0, PKG + "PrepareExchangeable", "accept", "void",
                        PKG + "message.server.ServerMessage", "reactor.core.publisher.SynchronousSink",
                        Spy.SM_NOARGS)));
    }

    /** A request on a closed connection is never sent and never disposed: no Span. */
    private boolean exchange(Map<String, Object> rec) {
        Object client = rec.get(THIS);
        Object exchangeable = rec.get(EXCHANGEABLE);
        if (!Boolean.TRUE.equals(dyn.call(client, "isConnected"))) {
            return false;
        }
        Object sql = null;
        if (!MULTI_QUERY.is(exchangeable)) {
            sql = dyn.get(exchangeable, "sql");
            if (sql == null) {
                sql = dyn.get(exchangeable, "query", "sql");
            }
            if (!(sql instanceof String)) {
                return false; // transaction control, login
            }
        }
        return spans.request(rec, exchangeable, spans.recent(client, (String) sql, true));
    }

    /** @return the exchangeable disposed just before on this thread, or null */
    private Object disposed() {
        R2dbcSpans.Frame frame = spans.frame();
        Object key = frame.pending;
        frame.pending = null;
        return key;
    }

    private boolean responseOver(Map<String, Object> rec) {
        Object key = disposed();
        Object cause = spans.frame().scope;
        return cause instanceof Throwable ? spans.failed(rec, key, cause) : spans.completed(rec, key);
    }
}
