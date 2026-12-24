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
import com.jitlogic.zorka.instrument.db.DbMetrics;

import java.util.Map;

import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.step;
import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.when;

/**
 * r2dbc-mariadb 1.1.4 to 1.4.2: a request and its response are a {@code client.Exchange}, the key of the {@code db}
 * Async Span, made on the thread that subscribes right after {@code SimpleClient#sendCommand}. Its SQL finds the
 * execution among the latest of the client ({@link R2dbcSpans#recent}).
 *
 * <p>End: {@code Exchange#emit} of the message that ends the response, or of an error, and {@code onError}. No driver
 * code runs at a cancel: an end of a response that nobody listens to any more is a cancel. A preparation is an exchange
 * of its own, which has a Span only when the server answers it with an error.</p>
 */
final class MariadbProbes {

    private static final String PKG = "org.mariadb.r2dbc.";
    private static final String CLIENT_CLASS = PKG + "client.SimpleClient";
    private static final String EXCHANGE_CLASS = PKG + "client.Exchange";
    private static final String SERVER_MESSAGE = PKG + "message.ServerMessage";

    private static final String THIS = "THIS";
    private static final String REQUEST = "REQUEST";
    private static final String MESSAGE = "MESSAGE";
    private static final String CAUSE = "CAUSE";

    private static final TypeCheck FAILOVER = TypeCheck.of(PKG + "client.FailoverClient");
    private static final TypeCheck ROW = TypeCheck.of(PKG + "message.server.RowPacket");
    private static final TypeCheck ERROR = TypeCheck.of(PKG + "message.server.ErrorPacket");

    private final Spy spy;
    private final Dyn dyn;
    private final ProbeGroup group;
    private final R2dbcSpans spans;

    MariadbProbes(ModuleContext ctx, ProbeGroup group, R2dbcSpans spans) {
        this.spy = ctx.spy();
        this.dyn = ctx.dyn();
        this.group = group;
        this.spans = spans;
    }

    void register() {
        spans.driver(new R2dbcDriver(PKG + "MariadbConnection", "mariadb") {
            @Override
            void connection(Object connection, Map<String, Object> attrs) {
                put(attrs, DbMetrics.NAMESPACE, dyn.field(dyn.field(connection, "configuration"), "database"));
                Object client = dyn.field(connection, "client");
                Object address = FAILOVER.is(client) ? null : dyn.field(client, "hostAddress");
                put(attrs, DbMetrics.SERVER, dyn.field(address, "host"));
                put(attrs, R2dbcSpans.PORT, dyn.field(address, "port"));
            }

            @Override
            void executing(Object statement, R2dbcSpans.Execution execution) {
                Object client = dyn.field(statement, "client");
                spans.keepRecent(FAILOVER.is(client) ? dyn.call(dyn.field(client, "client"), "get") : client, execution);
            }
        });
        link();
        end();
    }

    private void link() {
        group.add(
            spy.instrument("R2DBC_MARIADB_COMMAND")
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(REQUEST, 1), step(this::command))
                .include(
                    spy.byMethod(0, CLIENT_CLASS, "sendCommand", null, PKG + "message.ClientMessage",
                        PKG + "client.DecoderState", "String", "boolean", Spy.SM_NOARGS),
                    spy.byMethod(0, CLIENT_CLASS, "sendCommand", null, PKG + "message.client.PreparePacket",
                        PKG + "message.client.ExecutePacket", "boolean", Spy.SM_NOARGS),
                    // how the driver waits for a handshake: it sends no SQL, so nothing left before is taken
                    spy.byMethod(0, CLIENT_CLASS, "receive", null, PKG + "client.DecoderState", Spy.SM_NOARGS)),

            spy.instrument("R2DBC_MARIADB_BEGIN")
                .onReturn(spy.fetchArg(THIS, 0), when(this::exchange), spans.begin(),
                    step(rec -> spans.opened(rec.get(THIS))))
                .include(spy.byMethod(0, EXCHANGE_CLASS, "<init>", null)));
    }

    private void end() {
        group.add(
            // called for every message, so for every row: the first check has to be cheap
            spy.instrument("R2DBC_MARIADB_END")
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(MESSAGE, 1), when(rec ->
                    !ROW.is(rec.get(MESSAGE)) && answered(rec)), spans.end())
                .include(spy.byMethod(0, EXCHANGE_CLASS, "emit", null, SERVER_MESSAGE, Spy.SM_NOARGS)),

            spy.instrument("R2DBC_MARIADB_PREPARE_ERROR")
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(MESSAGE, 1), when(rec ->
                    ERROR.is(rec.get(MESSAGE))
                        && spans.request(rec, rec.get(THIS), spans.execution(rec.get(THIS)))),
                    spans.begin(), step(rec -> spans.opened(rec.get(THIS))), when(this::answered), spans.end())
                .include(spy.byMethod(0, EXCHANGE_CLASS, "emit", null, SERVER_MESSAGE, Spy.SM_NOARGS)),

            spy.instrument("R2DBC_MARIADB_IO_ERROR")
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(CAUSE, 1), when(rec ->
                    spans.failed(rec, rec.get(THIS), rec.get(CAUSE))), spans.end())
                .include(spy.byMethod(0, EXCHANGE_CLASS, "onError", "void", "Throwable", Spy.SM_NOARGS)));
    }

    /** Leaves the execution that sends this request for the exchange; null for what the driver sends for itself. */
    private void command(Map<String, Object> rec) {
        Object request = rec.get(REQUEST);
        Object sql = dyn.get(request, "sql");
        if (sql == null) {
            sql = dyn.get(request, "parser", "sql");
        }
        R2dbcSpans.Execution execution =
            sql instanceof String ? spans.recent(rec.get(THIS), (String) sql, true) : null;
        if (execution != null) {
            execution.bindings(1); // each binding is a request of its own
            execution.releaseParent(); // it stays on the thread when the driver makes no exchange
        }
        spans.frame().pending = execution;
    }

    private boolean exchange(Map<String, Object> rec) {
        R2dbcSpans.Frame frame = spans.frame();
        Object pending = frame.pending;
        frame.pending = null;
        Object exchange = rec.get(THIS);
        Object sql = dyn.get(exchange, "sql");
        // 1.1.4 makes the exchanges of BEGIN or COMMIT itself: they are not what was left
        if (!(pending instanceof R2dbcSpans.Execution)
            || sql instanceof String && !((R2dbcSpans.Execution) pending).sends((String) sql)) {
            return false;
        }
        if ("PREPARE_RESPONSE".equals(dyn.call(dyn.field(exchange, "initialState"), "name"))) {
            spans.remember(exchange, (R2dbcSpans.Execution) pending);
            return false;
        }
        return spans.request(rec, exchange, (R2dbcSpans.Execution) pending);
    }

    /** @return true when the Span ends with this message of the server */
    private boolean answered(Map<String, Object> rec) {
        Object exchange = rec.get(THIS);
        Object message = rec.get(MESSAGE);
        boolean last = Boolean.TRUE.equals(dyn.call(message, "ending"));
        if (Boolean.TRUE.equals(dyn.call(exchange, "isCancelled"))) {
            return last && spans.cancelled(rec, exchange);
        }
        return ERROR.is(message) ? spans.failed(rec, exchange, dyn.call(message, "sqlState"))
            : last && spans.completed(rec, exchange);
    }
}
