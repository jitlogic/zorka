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
import com.jitlogic.zorka.instrument.http.HttpModule;

/**
 * Spring Security outcomes (Module {@code security}, Probe Group {@code security}): authentication outcomes,
 * authorization decisions and bearer-token validation, as attributes on the current Span plus outcome metrics.
 * Security opens no Span but the {@code http} client Span of a token request and of a CAS ticket validation.
 *
 * <ul>
 *   <li>{@code SECURITY_AUTHENTICATION}: {@code AuthenticationManager.authenticate(Authentication)} of any
 *       implementation ({@code ProviderManager}, {@code ObservationAuthenticationManager}, …).</li>
 *   <li>{@code SECURITY_AUTHORIZATION}: {@code AuthorizationManager.check(Supplier, Object)} (6.0–6.5) and
 *       {@code authorize(Supplier, Object)} (6.4+), side by side; the second argument of any type, so a bridge and
 *       its typed method both match and the guard keeps one record.</li>
 *   <li>{@code SECURITY_TOKEN_JWT}, {@code SECURITY_TOKEN_OPAQUE}: {@code JwtDecoder.decode(String)},
 *       {@code OpaqueTokenIntrospector.introspect(String)}.</li>
 *   <li>{@code SECURITY_OAUTH2_TOKEN_CLIENT}, {@code SECURITY_CAS_VALIDATE}:
 *       {@code OAuth2AccessTokenResponseClient.getTokenResponse} and {@code TicketValidator.validate(String, String)},
 *       outer client begin points of {@code http} (guard {@code http.client}).</li>
 *   <li>{@code SECURITY_KERBEROS_VALIDATE}: {@code KerberosTicketValidator.validateTicket(byte[])}.</li>
 *   <li>{@code SECURITY_WEBAUTHN_REGISTER}: {@code WebAuthnRelyingPartyOperations.registerCredential}.</li>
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

    static final String TOKEN_CLIENT =
        "org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient";
    static final String CAS_VALIDATOR = "org.apereo.cas.client.validation.TicketValidator";

    static final String KERBEROS_VALIDATOR =
        "org.springframework.security.kerberos.authentication.KerberosTicketValidator";
    static final String RELYING_PARTY =
        "org.springframework.security.web.webauthn.management.WebAuthnRelyingPartyOperations";

    /** Exceptions of a refused CAS ticket. */
    public static final String BAD_TICKET = "org.apereo.cas.client.validation.TicketValidationException";
    public static final String BAD_PROXY_CHAIN =
        "org.apereo.cas.client.validation.InvalidProxyChainTicketValidationException";

    /** Exception of a refused Kerberos ticket. */
    public static final String BAD_CREDENTIALS =
        "org.springframework.security.authentication.BadCredentialsException";

    /** Argument type wildcard of a matcher. */
    private static final String ANY_TYPE = null;

    public SecurityModule(ModuleContext ctx) {
        super(ctx);
        HttpModule http = ctx.require(HttpModule.class);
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
                "opaque", BAD_OPAQUE),
            sec.tokenClient(http, spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, TOKEN_CLIENT, "getTokenResponse", null,
                ANY_TYPE)),
            sec.casValidate(http, spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, CAS_VALIDATOR, "validate", null,
                "java.lang.String", "java.lang.String"), BAD_TICKET, BAD_PROXY_CHAIN),
            sec.token("SECURITY_KERBEROS_VALIDATE",
                spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, KERBEROS_VALIDATOR, "validateTicket", null, "byte[]"),
                "kerberos", BAD_CREDENTIALS),
            sec.webauthnRegister(spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, RELYING_PARTY, "registerCredential",
                null, ANY_TYPE)));
    }
}
