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
package com.jitlogic.zorka.instrument.security;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;

/**
 * Spring Security outcomes (Module {@code security}, Probe Group {@code security}): authentication outcomes,
 * authorization decisions and bearer-token validation, as attributes on the current Span plus outcome metrics.
 * Security never opens a Span of its own.
 *
 * <ul>
 *   <li>{@code SECURITY_AUTHENTICATION}: {@code AuthenticationManager.authenticate(Authentication)} of any
 *       implementation ({@code ProviderManager}, {@code ObservationAuthenticationManager}, …).</li>
 *   <li>{@code SECURITY_AUTHORIZATION}: {@code AuthorizationManager.check(Supplier, Object)} (6.0–6.5) and
 *       {@code authorize(Supplier, Object)} (6.4+), side by side; the second argument of any type, so a bridge and
 *       its typed method both match and the guard keeps one record.</li>
 *   <li>{@code SECURITY_TOKEN_JWT}, {@code SECURITY_TOKEN_OPAQUE}: {@code JwtDecoder.decode(String)},
 *       {@code OpaqueTokenIntrospector.introspect(String)}.</li>
 * </ul>
 *
 * <p>Reactive Security is not covered: its outcomes come through a {@code Mono}, which a Probe cannot observe
 * without wrapping it.</p>
 */
public class SecurityModule extends AgentModule {

    static final String AUTHENTICATION_MANAGER =
        "org.springframework.security.authentication.AuthenticationManager";
    static final String AUTHENTICATION = "org.springframework.security.core.Authentication";
    static final String AUTHORIZATION_MANAGER = "org.springframework.security.authorization.AuthorizationManager";
    static final String SUPPLIER = "java.util.function.Supplier";
    static final String JWT_DECODER = "org.springframework.security.oauth2.jwt.JwtDecoder";
    static final String INTROSPECTOR =
        "org.springframework.security.oauth2.server.resource.introspection.OpaqueTokenIntrospector";

    /** Exceptions of an invalid JWT (exact class names). */
    public static final String BAD_JWT = "org.springframework.security.oauth2.jwt.BadJwtException";
    public static final String JWT_VALIDATION = "org.springframework.security.oauth2.jwt.JwtValidationException";
    /** Exception of an invalid opaque token. */
    public static final String BAD_OPAQUE =
        "org.springframework.security.oauth2.server.resource.introspection.BadOpaqueTokenException";

    /** Argument type wildcard of a matcher. */
    private static final String ANY_TYPE = null;

    public SecurityModule(ModuleContext ctx) {
        super(ctx);
        SecurityProbes sec = new SecurityProbes(ctx, SecurityProbes.MECHANISMS);
        Spy spy = ctx.spy();
        sec.group().add(
            sec.authentication(spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, AUTHENTICATION_MANAGER, "authenticate",
                null, AUTHENTICATION)),
            sec.authorization(
                spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, AUTHORIZATION_MANAGER, "check", null, SUPPLIER, ANY_TYPE),
                spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, AUTHORIZATION_MANAGER, "authorize", null, SUPPLIER,
                    ANY_TYPE)),
            sec.token("SECURITY_TOKEN_JWT",
                spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, JWT_DECODER, "decode", null, "java.lang.String"),
                "jwt", BAD_JWT, JWT_VALIDATION),
            sec.token("SECURITY_TOKEN_OPAQUE",
                spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, INTROSPECTOR, "introspect", null, "java.lang.String"),
                "opaque", BAD_OPAQUE));
    }
}
