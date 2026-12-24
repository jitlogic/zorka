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

import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;

import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.ADDING;
import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.EXECUTION;
import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.step;

/**
 * Probes of the R2DBC SPI, for every driver: what a statement or batch is made of, and the start of its execution. A
 * call through a pool, a proxy or a compiler bridge matches more than once; {@link R2dbcSpans} keeps the driver's.
 */
final class R2dbcSpiProbes {

    private static final String SPI = "io.r2dbc.spi.";
    private static final String THIS = "THIS";
    private static final String SQL = "SQL";
    private static final String STATEMENT = "STATEMENT";

    private final Spy spy;
    private final ProbeGroup group;
    private final R2dbcSpans spans;

    R2dbcSpiProbes(ModuleContext ctx, ProbeGroup group, R2dbcSpans spans) {
        this.spy = ctx.spy();
        this.group = group;
        this.spans = spans;
    }

    void register() {
        group.add(
            spy.instrument("R2DBC_STATEMENT")
                .onReturn(spy.fetchArg(THIS, 0), spy.fetchArg(SQL, 1), spy.fetchRetVal(STATEMENT), created(false))
                .include(spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, SPI + "Connection", "createStatement", null,
                    "String", Spy.SM_NOARGS)),

            spy.instrument("R2DBC_BATCH")
                .onReturn(spy.fetchArg(THIS, 0), spy.fetchRetVal(STATEMENT), created(true))
                .include(spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, SPI + "Connection", "createBatch", null,
                    Spy.SM_NOARGS)),

            spy.instrument("R2DBC_STATEMENT_ADD")
                .onEnter(spy.fetchArg(THIS, 0), adding())
                .onReturn(added())
                .onError(spans.leave(ADDING))
                .include(spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, SPI + "Statement", "add", null, Spy.SM_NOARGS)),

            spy.instrument("R2DBC_BATCH_ADD")
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(SQL, 1), adding())
                .onReturn(added())
                .onError(spans.leave(ADDING))
                .include(spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, SPI + "Batch", "add", null, "String",
                    Spy.SM_NOARGS)),

            spy.instrument("R2DBC_EXECUTE")
                .onEnter(spy.fetchArg(THIS, 0), step(rec -> spans.execute(rec, rec.get(THIS))))
                .onReturn(spans.leave(EXECUTION))
                .onError(spans.leave(EXECUTION))
                .include(
                    spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, SPI + "Statement", "execute", null, Spy.SM_NOARGS),
                    spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, SPI + "Batch", "execute", null, Spy.SM_NOARGS)));
    }

    private SpyProcessor created(boolean batch) {
        return step(rec -> {
            Object sql = rec.get(SQL);
            if (batch || sql instanceof String) {
                spans.created(rec.get(THIS), rec.get(STATEMENT), batch ? null : (String) sql);
            }
        });
    }

    private SpyProcessor adding() {
        return step(rec -> {
            R2dbcSpans.StatementInfo info = spans.statement(rec.get(THIS));
            if (info != null && spans.frame().adding != info) {
                spans.enter(rec, ADDING, info);
            }
        });
    }

    /** Counts what was added, once: only the outermost {@code add} of a statement gives the slot back. */
    private SpyProcessor added() {
        SpyProcessor leave = spans.leave(ADDING);
        return step(rec -> {
            R2dbcSpans.StatementInfo info = spans.frame().adding;
            leave.process(rec);
            if (info != null && spans.frame().adding != info) {
                Object sql = rec.get(SQL);
                info.add(sql instanceof String ? (String) sql : null);
            }
        });
    }
}
