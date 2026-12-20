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
package com.jitlogic.zorka.instrument.ldap;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;

/**
 * JNDI LDAP tracing (Module {@code ldap}), Probe Group {@code ldap}: {@code LDAP_SEARCH} on every
 * {@code InitialDirContext.search} overload and {@code LDAP_BIND} on the JDK LDAP context factory (the connect and
 * bind of {@code new InitialDirContext(env)}). The filter is recorded only when it is a {@code String}, sanitised by
 * {@link LdapFilters#sanitize}; filter arguments, matching attributes and environment keys other than
 * {@code java.naming.provider.url} are never read.
 */
public class LdapModule extends AgentModule {

    public LdapModule(ModuleContext ctx) {
        super(ctx);
        LdapProbes ldap = new LdapProbes(ctx);
        Spy spy = ctx.spy();

        ZabbixModule.tagMetadata(ctx, "LDAP");

        ldap.group().add(
            ldap.instrument("LDAP_SEARCH")
                .onEnter(spy.fetchArg("BASE", 1), spy.fetchArg("FILTER", 2),
                    ldap.begin("search"), ldap.searchAttrs())
                .onError(spy.fetchError("ERR"), ldap.error())
                .onSubmit(ldap.stats())
                .include(spy.byMethod(0, "javax.naming.directory.InitialDirContext", "search", null)),
            ldap.instrument("LDAP_BIND")
                .onEnter(spy.fetchArg("ENV", 1), ldap.begin("bind"),
                    ldap.trace() ? LdapProbes.jndiServer("ENV") : null, ldap.serverAttrs())
                .onError(spy.fetchError("ERR"), ldap.error())
                .onSubmit(ldap.stats())
                .include(spy.byMethod(0, "com.sun.jndi.ldap.LdapCtxFactory", "getInitialContext", null,
                    "java.util.Hashtable")));
    }
}
