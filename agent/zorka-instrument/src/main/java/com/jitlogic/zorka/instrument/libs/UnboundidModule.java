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
package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;
import com.jitlogic.zorka.instrument.ldap.LdapProbes;

/**
 * UnboundID LDAP SDK tracing (Module {@code libs/unboundid}), Probe Group {@code ldap}: {@code UNBOUNDID_CONNECT},
 * {@code _BIND}, {@code _SEARCH}. Every public {@code connect} overload of {@code LDAPConnection} ends in
 * {@code connect(String, InetAddress, int, int)}: only that one is matched, so a connect is one Span and one count.
 * Bind and search record the connected server, the result code and (search) the entry count and the sanitised
 * filter; never the bind DN or the bind request's credentials.
 */
public class UnboundidModule extends AgentModule {

    private static final String CONNECTION = "com.unboundid.ldap.sdk.LDAPConnection";

    public UnboundidModule(ModuleContext ctx) {
        super(ctx);
        LdapProbes ldap = new LdapProbes(ctx);
        Spy spy = ctx.spy();
        boolean trace = ldap.trace();

        ldap.group().add(
            ldap.instrument("UNBOUNDID_CONNECT")
                .onEnter(spy.fetchArg("HOST", 1), spy.fetchArg("PORT", 3), ldap.begin("connect"), ldap.serverAttrs())
                .onError(spy.fetchError("ERR"), spy.get("RC", "ERR", "resultCode", "intValue"), ldap.error())
                .onSubmit(ldap.stats())
                .include(spy.byMethod(0, CONNECTION, "connect", "void",
                    "java.lang.String", "java.net.InetAddress", "int", "int")),
            ldap.instrument("UNBOUNDID_BIND")
                .onEnter(spy.fetchArg("THIS", 0), ldap.begin("bind"),
                    trace ? spy.subchain(spy.get("HOST", "THIS", "connectedAddress"),
                        spy.get("PORT", "THIS", "connectedPort"), ldap.serverAttrs()) : null)
                .onReturn(spy.fetchRetVal("RET"), spy.get("RC", "RET", "resultCode", "intValue"), ldap.returned())
                .onError(spy.fetchError("ERR"), spy.get("RC", "ERR", "resultCode", "intValue"), ldap.error())
                .onSubmit(ldap.stats())
                .include(spy.byMethod(0, CONNECTION, "bind",
                    "com.unboundid.ldap.sdk.BindResult", "com.unboundid.ldap.sdk.BindRequest")),
            ldap.instrument("UNBOUNDID_SEARCH")
                .onEnter(spy.fetchArg("THIS", 0), spy.fetchArg("REQ", 1), ldap.begin("search"),
                    trace ? spy.subchain(spy.get("HOST", "THIS", "connectedAddress"),
                        spy.get("PORT", "THIS", "connectedPort"), ldap.serverAttrs(),
                        spy.get("BASE", "REQ", "baseDN"), spy.get("FILTER_OBJ", "REQ", "filter"),
                        LdapProbes.text("FILTER", "FILTER_OBJ"), ldap.searchAttrs()) : null)
                .onReturn(spy.fetchRetVal("RET"), spy.get("RC", "RET", "resultCode", "intValue"),
                    spy.get("ROWS", "RET", "entryCount"), ldap.returned())
                .onError(spy.fetchError("ERR"), spy.get("RC", "ERR", "resultCode", "intValue"), ldap.error())
                .onSubmit(ldap.stats())
                .include(spy.byMethod(0, CONNECTION, "search",
                    "com.unboundid.ldap.sdk.SearchResult", "com.unboundid.ldap.sdk.SearchRequest")));

        ZabbixModule.tagMetadata(ctx, "LDAP");
    }
}
