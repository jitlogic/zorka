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
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.instrument.TypeCheck;
import com.jitlogic.zorka.instrument.db.DbMetrics;
import com.jitlogic.zorka.instrument.db.WeakIdentityMap;

import java.util.HashMap;
import java.util.Map;

import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.EXECUTION;
import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.LINK;
import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.SCOPE;
import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.step;
import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.when;

/**
 * r2dbc-mssql 1.0.2 to 1.0.7: every flow of messages ends in a {@code FluxDiscardOnCancel}. The {@code exchange}
 * method that assembles one gives it the execution of its SQL ({@link R2dbcSpans#recent}); its subscriber is the key
 * of the {@code db} Async Span, which ends at {@code onComplete}, {@code onError}, {@code cancel} or an
 * {@code ErrorToken}. A cursor's flow also cancels that subscriber itself when its result is complete.
 *
 * <p>A connection keeps no address, so it is read where its options are made from the configuration.</p>
 */
final class MssqlProbes {

    private static final String PKG = "io.r2dbc.mssql.";
    private static final String CLIENT = PKG + "client.Client";
    private static final String CODECS = PKG + "codec.Codecs";
    private static final String FLUX_CLASS = PKG + "util.FluxDiscardOnCancel";
    private static final String SUBSCRIBER_CLASS = FLUX_CLASS + "$FluxDiscardOnCancelSubscriber";
    private static final String RPC_FLOW = PKG + "RpcQueryMessageFlow";

    private static final String THIS = "THIS";
    private static final String CLIENT_ARG = "CLIENT";
    private static final String SQL = "SQL";
    private static final String SUBSCRIBER = "SUBSCRIBER";
    private static final String MESSAGE = "MESSAGE";
    private static final String CAUSE = "CAUSE";
    private static final String OPTIONS = "OPTIONS";

    private static final TypeCheck ERROR_TOKEN = TypeCheck.of(PKG + "message.token.ErrorToken");

    private final Spy spy;
    private final Dyn dyn;
    private final ProbeGroup group;
    private final R2dbcSpans spans;
    /** The address attributes under the {@code ConnectionOptions} made of the configuration that has them. */
    private final WeakIdentityMap<Map<String, Object>> addresses;

    MssqlProbes(ModuleContext ctx, ProbeGroup group, R2dbcSpans spans) {
        this.spy = ctx.spy();
        this.dyn = ctx.dyn();
        this.group = group;
        this.spans = spans;
        this.addresses = new WeakIdentityMap<Map<String, Object>>(spans.limit());
    }

    void register() {
        spans.driver(new R2dbcDriver(PKG + "MssqlConnection", "mssql") {
            @Override
            void connection(Object connection, Map<String, Object> attrs) {
                Map<String, Object> address = addresses.get(dyn.field(connection, "connectionOptions"));
                if (address != null) {
                    attrs.putAll(address);
                }
            }

            @Override
            void executing(Object statement, R2dbcSpans.Execution execution) {
                spans.keepRecent(dyn.field(statement, "client"), execution);
            }
        });
        address();
        exchanges();
        flux();
        end();
    }

    private void address() {
        group.add(spy.instrument("R2DBC_MSSQL_OPTIONS")
            .onReturn(spy.fetchArg(THIS, 0), spy.fetchRetVal(OPTIONS), step(rec -> {
                Object configuration = rec.get(THIS);
                Map<String, Object> attrs = new HashMap<String, Object>(4);
                R2dbcDriver.put(attrs, DbMetrics.NAMESPACE, dyn.field(configuration, "database"));
                R2dbcDriver.put(attrs, DbMetrics.SERVER, dyn.field(configuration, "host"));
                R2dbcDriver.put(attrs, R2dbcSpans.PORT, dyn.field(configuration, "port"));
                R2dbcSpans.keep(addresses, rec.get(OPTIONS), attrs);
            }))
            .include(spy.byMethod(0, PKG + "MssqlConnectionConfiguration", "toConnectionOptions", null)));
    }

    private void exchanges() {
        String query = PKG + "QueryMessageFlow";
        exchange("R2DBC_MSSQL_EXCHANGE", 0, 1,
            spy.byMethod(0, query, "exchange", null, CLIENT, "String", Spy.SM_NOARGS),
            spy.byMethod(0, RPC_FLOW, "exchange", null, CLIENT, "String", PKG + "Binding", Spy.SM_NOARGS));
        exchange("R2DBC_MSSQL_CURSOR", 0, 2,
            spy.byMethod(0, RPC_FLOW, "exchange", null, CLIENT, CODECS, "String", "int", Spy.SM_NOARGS));
        exchange("R2DBC_MSSQL_PREPARED", 1, 3,
            spy.byMethod(0, RPC_FLOW, "exchange", null, PKG + "PreparedStatementCache", CLIENT, CODECS, "String",
                PKG + "Binding", "int", Spy.SM_NOARGS));
    }

    private void exchange(String name, int client, int sql, SpyMatcher... methods) {
        group.add(spy.instrument(name)
            .onEnter(spy.fetchArg(CLIENT_ARG, client), spy.fetchArg(SQL, sql), step(rec -> {
                Object sent = rec.get(SQL);
                R2dbcSpans.Execution execution =
                    sent instanceof String ? spans.recent(rec.get(CLIENT_ARG), (String) sent, true) : null;
                if (execution != null) {
                    execution.bindings(1); // each binding is a flow of its own
                }
                spans.enter(rec, EXECUTION, execution);
            }))
            .onReturn(spans.leave(EXECUTION))
            .onError(spans.leave(EXECUTION))
            .include(methods));
    }

    private void flux() {
        group.add(
            spy.instrument("R2DBC_MSSQL_FLUX")
                .onReturn(spy.fetchArg(THIS, 0), step(rec -> spans.assembled(rec.get(THIS))))
                .include(spy.byMethod(0, FLUX_CLASS, "<init>", null)),

            spy.instrument("R2DBC_MSSQL_SUBSCRIBE")
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(SUBSCRIBER, 1), step(rec ->
                    spans.subscribe(rec, rec.get(THIS), rec.get(SUBSCRIBER))))
                .onReturn(spans.leave(LINK))
                .onError(spans.leave(LINK))
                .include(spy.byMethod(0, FLUX_CLASS, "subscribe", "void", "reactor.core.CoreSubscriber",
                    Spy.SM_NOARGS)),

            spy.instrument("R2DBC_MSSQL_BEGIN")
                .onReturn(spy.fetchArg(THIS, 0), when(rec -> spans.request(rec, rec.get(THIS))), spans.begin(),
                    step(rec -> spans.opened(rec.get(THIS))))
                .include(spy.byMethod(0, SUBSCRIBER_CLASS, "<init>", null)));
    }

    private void end() {
        group.add(
            spy.instrument("R2DBC_MSSQL_COMPLETE")
                .onEnter(spy.fetchArg(THIS, 0), when(rec -> spans.completed(rec, rec.get(THIS))), spans.end())
                .include(spy.byMethod(0, SUBSCRIBER_CLASS, "onComplete", "void", Spy.SM_NOARGS)),

            spy.instrument("R2DBC_MSSQL_IO_ERROR")
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(CAUSE, 1), when(rec ->
                    spans.failed(rec, rec.get(THIS), rec.get(CAUSE))), spans.end())
                .include(spy.byMethod(0, SUBSCRIBER_CLASS, "onError", "void", "Throwable", Spy.SM_NOARGS)),

            // called for every token, so for every row: the first check has to be cheap
            spy.instrument("R2DBC_MSSQL_ERROR")
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(MESSAGE, 1), when(rec ->
                    ERROR_TOKEN.is(rec.get(MESSAGE))
                        && spans.failed(rec, rec.get(THIS), dyn.call(rec.get(MESSAGE), "getNumber"))), spans.end())
                .include(spy.byMethod(0, SUBSCRIBER_CLASS, "onNext", "void", "Object", Spy.SM_NOARGS)),

            spy.instrument("R2DBC_MSSQL_CURSOR_COMPLETE")
                .onEnter(step(rec -> spans.enter(rec, SCOPE, Boolean.TRUE)))
                .onReturn(spans.leave(SCOPE))
                .onError(spans.leave(SCOPE))
                .include(spy.byMethod(0, RPC_FLOW + "$OnCursorComplete", "run", "void", Spy.SM_NOARGS)),

            spy.instrument("R2DBC_MSSQL_CANCEL")
                .onEnter(spy.fetchArg(THIS, 0), when(rec ->
                    spans.frame().scope != Boolean.TRUE && spans.cancelled(rec, rec.get(THIS))), spans.end())
                .include(spy.byMethod(0, SUBSCRIBER_CLASS, "cancel", "void", Spy.SM_NOARGS)));
    }
}
