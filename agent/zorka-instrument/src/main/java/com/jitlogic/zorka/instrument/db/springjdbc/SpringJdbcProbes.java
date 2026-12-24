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
package com.jitlogic.zorka.instrument.db.springjdbc;

import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.instrument.db.jdbc.JdbcModule;

import java.util.Locale;

/**
 * One Probe per API method, on every implementation of the API's interface. Each opens a frame of JDBC's
 * logical-operation context; one guard for all of them, so that an operation that runs through another one (the named
 * template and the client delegate to the template) or in its callback keeps the outer name.
 *
 * <p>The default methods of {@code JdbcClient}'s specs ({@code single}, {@code singleValue}, …) are not declared by
 * the implementations: they are named after the method they call.</p>
 */
final class SpringJdbcProbes {

    private static final String GUARD = "spring.jdbc";
    private static final String OP = "SPRING_JDBC_OP";
    private static final String ATTRIBUTE = "spring.jdbc.operation";

    private static final String CORE = "org.springframework.jdbc.core.";
    private static final String CLIENT = CORE + "simple.JdbcClient$";

    private static final String[] TEMPLATE_METHODS = {"batchUpdate", "call", "execute", "query", "queryForList",
        "queryForMap", "queryForObject", "queryForRowSet", "queryForStream", "update"};

    private static final String[] NAMED_TEMPLATE_METHODS = {"batchUpdate", "execute", "query", "queryForList",
        "queryForMap", "queryForObject", "queryForRowSet", "queryForStream", "update"};

    private final Spy spy;
    private final ProbeGroup group;

    SpringJdbcProbes(ModuleContext ctx, ProbeGroup group) {
        this.spy = ctx.spy();
        this.group = group;
    }

    void operations(JdbcModule jdbc) {
        for (String method : TEMPLATE_METHODS) {
            operation(jdbc, "TEMPLATE", "JdbcTemplate", CORE + "JdbcOperations", method);
        }
        for (String method : NAMED_TEMPLATE_METHODS) {
            operation(jdbc, "NAMED_TEMPLATE", "NamedParameterJdbcTemplate",
                CORE + "namedparam.NamedParameterJdbcOperations", method);
        }
        for (String method : new String[]{"query", "update"}) {
            operation(jdbc, "CLIENT", "JdbcClient", CLIENT + "StatementSpec", method);
        }
        for (String method : new String[]{"listOfRows", "rowSet", "singleColumn", "singleRow"}) {
            operation(jdbc, "CLIENT", "JdbcClient", CLIENT + "ResultQuerySpec", method);
        }
        for (String method : new String[]{"list", "stream"}) {
            operation(jdbc, "CLIENT", "JdbcClient", CLIENT + "MappedQuerySpec", method);
        }
        // spring-jdbc 7.1
        probe(jdbc, "SPRING_JDBC_CLIENT_BATCH", "JdbcClient.batch", CLIENT + "BatchSpec", "update");
    }

    private void operation(JdbcModule jdbc, String api, String prefix, String iface, String method) {
        String name = method.replaceAll("([A-Z])", "_$1").toUpperCase(Locale.ROOT);
        probe(jdbc, "SPRING_JDBC_" + api + "_" + name, prefix + "." + method, iface, method);
    }

    private void probe(JdbcModule jdbc, String name, String operation, String iface, String method) {
        group.add(spy.instrument(name)
            .guard(GUARD)
            .onEnter(spy.put(OP, operation), jdbc.opBegin(ATTRIBUTE, OP))
            .onReturn(jdbc.opEnd())
            .onError(jdbc.opEnd())
            .include(spy.byAnyInterfaceAndMethod(iface, method)));
    }
}
