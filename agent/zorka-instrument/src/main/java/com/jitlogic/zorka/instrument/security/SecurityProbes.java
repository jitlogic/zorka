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

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * What the Modules of Probe Group {@code security} build their Probes from: the group, its three metrics, the
 * mechanism table and the three Probe chains (authentication, authorization, token validation). Every Probe has
 * its own re-entry guard, so only the outermost call of its kind on a thread records. Attributes go to the current
 * Span ({@code tracer.attr}): the request's {@code http} server Span in the filter chain, the innermost open Span
 * for method security, nothing without a Span. Probes read only class names, {@code isGranted()} of an
 * authorization result and the class name of a thrown exception: never credentials, tokens, claims, principals or
 * arguments.
 *
 * <p>Record fields: {@code SEC_ARG}, {@code SEC_RET}, {@code SEC_ERR} (fetched), {@code SEC_MECH},
 * {@code SEC_OUTCOME}, {@code SEC_REASON}, {@code SEC_DECISION}, {@code SEC_DENIED}, {@code SEC_TYPE}.</p>
 */
public final class SecurityProbes {

    /** Name of the Probe Group. */
    public static final String GROUP = "security";

    /** Re-entry guards, one per Probe kind. */
    public static final String GUARD_AUTHENTICATION = "security.authentication";
    public static final String GUARD_AUTHORIZATION = "security.authorization";
    public static final String GUARD_TOKEN = "security.token";

    /** Attributes. */
    public static final String MECHANISM = "security.authentication.mechanism";
    public static final String AUTH_OUTCOME = "security.authentication.outcome";
    public static final String FAILURE_REASON = "security.authentication.failure_reason";
    public static final String DECISION = "security.authorization.decision";
    public static final String TOKEN_TYPE = "security.token.type";
    public static final String TOKEN_OUTCOME = "security.token.outcome";

    /** Mechanism of a request token class the table does not know. */
    public static final String OTHER = "other";

    /**
     * Exact class name of the request token → {@code security.authentication.mechanism}. Form login and HTTP Basic
     * both send a {@code UsernamePasswordAuthenticationToken}, so both are {@code password}.
     */
    public static final Map<String, String> MECHANISMS;

    static {
        Map<String, String> m = new HashMap<String, String>();
        m.put("org.springframework.security.authentication.UsernamePasswordAuthenticationToken", "password");
        m.put("org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken",
            "bearer");
        // deprecated twin of 6.x
        m.put("org.springframework.security.oauth2.server.resource.BearerTokenAuthenticationToken", "bearer");
        m.put("org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken",
            "pre_authenticated");
        m.put("org.springframework.security.authentication.RememberMeAuthenticationToken", "remember_me");
        m.put("org.springframework.security.authentication.ott.OneTimeTokenAuthenticationToken", "one_time_token");
        m.put("org.springframework.security.authentication.AnonymousAuthenticationToken", "anonymous");
        MECHANISMS = Collections.unmodifiableMap(m);
    }

    static final String F_ARG = "SEC_ARG";
    static final String F_RET = "SEC_RET";
    static final String F_ERR = "SEC_ERR";
    static final String F_MECH = "SEC_MECH";
    static final String F_OUTCOME = "SEC_OUTCOME";
    static final String F_REASON = "SEC_REASON";
    static final String F_DECISION = "SEC_DECISION";
    static final String F_DENIED = "SEC_DENIED";
    static final String F_TYPE = "SEC_TYPE";

    private final Spy spy;
    private final Tracer tracer;
    private final Dyn dyn;
    private final ProbeGroup group;
    private final boolean trace;
    private final Map<String, String> mechanisms;
    private final CallMetric authentication;
    private final CounterMetric decisions;
    private final CallMetric tokens;

    /**
     * Declares the group {@code security} and its metrics.
     *
     * @param mechanisms the mechanism table: {@link #MECHANISMS}, or a copy with more rows
     */
    public SecurityProbes(ModuleContext ctx, Map<String, String> mechanisms) {
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
        this.group = ctx.group(GROUP);
        this.trace = ctx.require(TracerModule.class).traceEnabled();
        this.mechanisms = Collections.unmodifiableMap(new HashMap<String, String>(mechanisms));
        this.authentication = group.metrics().call("security.authentication.duration", "s",
            "security.authentication", MECHANISM);
        this.decisions = group.metrics().counter("security.authorization.decisions", "{decision}",
            "security.authorization", DECISION);
        this.tokens = group.metrics().call("security.token.validation.duration", "s", "security.token",
            TOKEN_TYPE);
    }

    /** @return the Probe Group {@code security} */
    public ProbeGroup group() {
        return group;
    }

    /**
     * @return Probe {@code SECURITY_AUTHENTICATION} on methods taking the request token as argument 1 and returning
     *         the result: mechanism from the token's class name, outcome {@code success} (non-null result),
     *         {@code none} (null) or {@code failure} (thrown; {@code failure_reason} and {@code error.type} are the
     *         exception class name), metric {@code security.authentication.duration}
     */
    public SpyDefinition authentication(SpyMatcher... matchers) {
        return spy.instrument("SECURITY_AUTHENTICATION").guard(GUARD_AUTHENTICATION)
            .include(matchers)
            .onEnter(spy.fetchArg(F_ARG, 1), mechanism())
            .onReturn(spy.fetchRetVal(F_RET), authenticated(),
                trace ? spy.subchain(tracer.attr(MECHANISM, F_MECH), tracer.attr(AUTH_OUTCOME, F_OUTCOME)) : null)
            .onError(spy.fetchError(F_ERR), failed(),
                trace ? spy.subchain(tracer.attr(MECHANISM, F_MECH), tracer.attr(AUTH_OUTCOME, F_OUTCOME),
                    tracer.attr(FAILURE_REASON, F_REASON)) : null)
            .onSubmit(spy.callStats(authentication, "T", F_MECH));
    }

    /**
     * @return Probe {@code SECURITY_AUTHORIZATION} on methods returning an authorization result: decision
     *         {@code granted}/{@code denied} from its {@code isGranted()}, {@code abstain} (null), {@code error}
     *         (thrown), counted in {@code security.authorization.decisions}; the attribute only for {@code denied},
     *         so a later grant never clears it
     */
    public SpyDefinition authorization(SpyMatcher... matchers) {
        return spy.instrument("SECURITY_AUTHORIZATION").guard(GUARD_AUTHORIZATION)
            .include(matchers)
            .onReturn(spy.fetchRetVal(F_RET), decided(), trace ? tracer.attr(DECISION, F_DENIED) : null)
            .onError(spy.put(F_DECISION, "error"))
            .onSubmit(spy.count(decisions, F_DECISION));
    }

    /**
     * @param name     Probe name
     * @param matcher  methods taking the token string and returning the validated token
     * @param type     {@code security.token.type}
     * @param invalids exact class names of the exceptions that mean an invalid token; any other exception is an
     *                 {@code error}
     * @return a token validation Probe (guard {@code security.token}): outcome {@code valid}, {@code invalid} or
     *         {@code error}, metric {@code security.token.validation.duration} whose errors are the thrown
     *         exception's class
     */
    public SpyDefinition token(String name, SpyMatcher matcher, String type, String... invalids) {
        return spy.instrument(name).guard(GUARD_TOKEN)
            .include(matcher)
            .onEnter(spy.put(F_TYPE, type))
            .onReturn(spy.put(F_OUTCOME, "valid"), trace ? tokenAttrs() : null)
            .onError(spy.fetchError(F_ERR), tokenFailed(invalids), trace ? tokenAttrs() : null)
            .onSubmit(spy.callStats(tokens, "T", F_TYPE));
    }

    private SpyProcessor tokenAttrs() {
        return spy.subchain(tracer.attr(TOKEN_TYPE, F_TYPE), tracer.attr(TOKEN_OUTCOME, F_OUTCOME));
    }

    /** @return {@code SEC_MECH} from the class name of {@code SEC_ARG} ({@value #OTHER} when unknown or null) */
    SpyProcessor mechanism() {
        return rec -> {
            Object token = rec.get(F_ARG);
            String m = token != null ? mechanisms.get(token.getClass().getName()) : null;
            rec.put(F_MECH, m != null ? m : OTHER);
            return rec;
        };
    }

    static SpyProcessor authenticated() {
        return rec -> {
            rec.put(F_OUTCOME, rec.get(F_RET) != null ? "success" : "none");
            return rec;
        };
    }

    static SpyProcessor failed() {
        return rec -> {
            rec.put(F_OUTCOME, "failure");
            String type = className(rec.get(F_ERR));
            if (type != null) {
                rec.put(F_REASON, type);
                rec.put(Spy.ERROR_TYPE, type);
            }
            return rec;
        };
    }

    /** @return {@code SEC_DECISION} (and {@code SEC_DENIED} for a denial) from the result in {@code SEC_RET} */
    SpyProcessor decided() {
        return rec -> {
            Object result = rec.get(F_RET);
            if (result == null) {
                rec.put(F_DECISION, "abstain");
                return rec;
            }
            Object granted = dyn.call(result, "isGranted");
            if (Boolean.TRUE.equals(granted)) {
                rec.put(F_DECISION, "granted");
            } else if (Boolean.FALSE.equals(granted)) {
                rec.put(F_DECISION, "denied");
                rec.put(F_DENIED, "denied");
            }
            return rec;
        };
    }

    static SpyProcessor tokenFailed(String... invalids) {
        final Set<String> invalid = new HashSet<String>(Arrays.asList(invalids));
        return rec -> {
            String type = className(rec.get(F_ERR));
            rec.put(F_OUTCOME, type != null && invalid.contains(type) ? "invalid" : "error");
            if (type != null) {
                rec.put(Spy.ERROR_TYPE, type);
            }
            return rec;
        };
    }

    static String className(Object o) {
        return o != null ? o.getClass().getName() : null;
    }
}
