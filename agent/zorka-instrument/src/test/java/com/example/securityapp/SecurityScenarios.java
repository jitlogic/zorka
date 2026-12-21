package com.example.securityapp;

import com.example.http.OuterClient;
import com.example.http.Wire;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.RememberMeAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.ott.OneTimeTokenAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken;
import org.springframework.security.oauth2.server.resource.introspection.BadOpaqueTokenException;
import org.springframework.security.oauth2.server.resource.introspection.OAuth2IntrospectionException;
import org.springframework.security.oauth2.server.resource.introspection.OpaqueTokenIntrospector;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Supplier;

/**
 * Spring Security calls through the fakes, as the filter chain and method security make them; the test reaches them
 * through {@code TransformingLoader.call} with JDK types only. Every entry point returns {@code result} (the value
 * the caller got is the one the fake returned), {@code thrown} (class name of the exception the caller got, or null)
 * and {@code sameThrown} (it is the very exception the fake threw).
 *
 * <p>Flags: {@code parent} (run inside an outer HTTP client Span of {@code test/http-ext}), {@code nested} (the
 * call goes through a manager or decoder that delegates to a second one), {@code hostile} (the token, the result
 * or the exception throws from every method the Probes could touch).</p>
 */
public final class SecurityScenarios {

    /** What hostile objects throw. */
    public static final class Hostile extends RuntimeException {
        public Hostile(String where) {
            super("hostile: " + where);
        }
    }

    private SecurityScenarios() {
    }

    // ---------------------------------------------------------------- authentication

    /** A token whose every method throws. */
    public static final class HostileToken extends AbstractAuthenticationToken {
        public HostileToken() {
            super(null, null, false);
        }

        @Override
        public Object getCredentials() {
            throw new Hostile("getCredentials");
        }

        @Override
        public Object getPrincipal() {
            throw new Hostile("getPrincipal");
        }

        @Override
        public String getName() {
            throw new Hostile("getName");
        }

        @Override
        public String toString() {
            throw new Hostile("toString");
        }

        @Override
        public int hashCode() {
            throw new Hostile("hashCode");
        }
    }

    /** A failure whose message and string form throw. */
    public static final class HostileFailure extends BadCredentialsException {
        public HostileFailure() {
            super("unused");
        }

        @Override
        public String getMessage() {
            throw new Hostile("getMessage");
        }

        @Override
        public String toString() {
            throw new Hostile("toString");
        }
    }

    /** A token of a class the mechanism table does not know. */
    public static final class CustomToken extends AbstractAuthenticationToken {
        public CustomToken(Object principal, Object credentials) {
            super(principal, credentials, false);
        }
    }

    static Authentication token(String mechanism, String principal, String credentials) {
        if ("password".equals(mechanism)) {
            return new UsernamePasswordAuthenticationToken(principal, credentials, false);
        } else if ("bearer".equals(mechanism)) {
            return new BearerTokenAuthenticationToken(principal, credentials, false);
        } else if ("pre_authenticated".equals(mechanism)) {
            return new PreAuthenticatedAuthenticationToken(principal, credentials, false);
        } else if ("remember_me".equals(mechanism)) {
            return new RememberMeAuthenticationToken(principal, credentials, false);
        } else if ("one_time_token".equals(mechanism)) {
            return new OneTimeTokenAuthenticationToken(principal, credentials, false);
        } else if ("anonymous".equals(mechanism)) {
            return new AnonymousAuthenticationToken(principal, credentials, false);
        } else if ("hostile".equals(mechanism)) {
            return new HostileToken();
        }
        return new CustomToken(principal, credentials);
    }

    /**
     * One authentication through a {@code ProviderManager} (with {@code nested}: a child manager whose provider has
     * no answer, and its parent, which decides).
     *
     * @param mechanism   row of the mechanism table ({@code password}, …), {@code hostile} or anything else for
     *                    an unknown token class
     * @param outcome     {@code success}, {@code failure} ({@code BadCredentialsException}), {@code hostileFailure}
     *                    or {@code none} (null result)
     * @param principal   principal of the token
     * @param credentials credentials of the token, also the message of the failure
     */
    public static Map<String, Object> authenticate(String mechanism, String outcome, final String principal,
                                                   final String credentials, String flags) {
        final List<String> f = flags(flags);
        final Authentication request = token(mechanism, principal, credentials);
        final RuntimeException failure = "failure".equals(outcome) ? new BadCredentialsException(credentials)
            : "hostileFailure".equals(outcome) ? new HostileFailure() : null;
        final Authentication success = "success".equals(outcome)
            ? new UsernamePasswordAuthenticationToken(principal, null, true) : null;
        ProviderManager.Provider provider = new ProviderManager.Provider() {
            @Override
            public Authentication authenticate(Authentication authentication) {
                if (failure != null) {
                    throw failure;
                }
                return success;
            }
        };
        final AuthenticationManager manager = f.contains("nested")
            ? new ProviderManager(null, new ProviderManager(provider, null))
            : new ProviderManager(provider, null);
        return run(f, failure, success, new Callable<Object>() {
            @Override
            public Object call() {
                return manager.authenticate(request);
            }
        });
    }

    // ---------------------------------------------------------------- authorization

    /** A result whose {@code isGranted()} throws. */
    public static final class HostileResult implements AuthorizationResult {
        @Override
        public boolean isGranted() {
            throw new Hostile("isGranted");
        }

        @Override
        public String toString() {
            throw new Hostile("toString");
        }
    }

    /** 6.0–6.3 shape: only {@code check}. */
    public static final class CheckManager implements AuthorizationManager<Object> {
        final AuthorizationDecision decision;
        final RuntimeException failure;

        CheckManager(AuthorizationDecision decision, RuntimeException failure) {
            this.decision = decision;
            this.failure = failure;
        }

        @Override
        public AuthorizationDecision check(Supplier<Authentication> authentication, Object object) {
            if (failure != null) {
                throw failure;
            }
            return decision;
        }
    }

    /** 7.x shape: only {@code authorize}. */
    public static final class AuthorizeManager implements AuthorizationManager<Object> {
        final AuthorizationResult result;
        final RuntimeException failure;

        AuthorizeManager(AuthorizationResult result, RuntimeException failure) {
            this.result = result;
            this.failure = failure;
        }

        @Override
        public AuthorizationResult authorize(Supplier<Authentication> authentication, Object object) {
            if (failure != null) {
                throw failure;
            }
            return result;
        }
    }

    /** Generic in {@code T} with a concrete type argument: javac emits a bridge {@code check(Supplier, Object)}. */
    public static final class TypedManager implements AuthorizationManager<String> {
        final AuthorizationDecision decision;
        final RuntimeException failure;

        TypedManager(AuthorizationDecision decision, RuntimeException failure) {
            this.decision = decision;
            this.failure = failure;
        }

        @Override
        public AuthorizationDecision check(Supplier<Authentication> authentication, String object) {
            if (failure != null) {
                throw failure;
            }
            return decision;
        }
    }

    /** A delegating manager (as {@code RequestMatcherDelegatingAuthorizationManager}): asks another one. */
    public static final class DelegatingManager implements AuthorizationManager<Object> {
        final AuthorizationManager<Object> delegate;

        DelegatingManager(AuthorizationManager<Object> delegate) {
            this.delegate = delegate;
        }

        @Override
        public AuthorizationResult authorize(Supplier<Authentication> authentication, Object object) {
            return delegate.authorize(authentication, object);
        }

        @Override
        public AuthorizationDecision check(Supplier<Authentication> authentication, Object object) {
            return delegate.check(authentication, object);
        }
    }

    /**
     * One authorization decision.
     *
     * @param shape    {@code check} (6.x manager called through {@code check}), {@code checkViaAuthorize} (6.x
     *                 manager called through the interface's default {@code authorize}), {@code authorize} (7.x
     *                 manager), {@code typed} (bridge), {@code delegating} (a delegating manager over a 6.x one,
     *                 called through {@code authorize})
     * @param decision {@code granted}, {@code denied}, {@code abstain} (null), {@code error} (an exception) or
     *                 {@code hostile} (a result whose {@code isGranted()} throws; 7.x shape only)
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static Map<String, Object> authorize(String shape, String decision, final String principal,
                                                String flags) {
        final List<String> f = flags(flags);
        final RuntimeException failure = "error".equals(decision)
            ? new IllegalStateException("denied for " + principal) : null;
        AuthorizationDecision d = "granted".equals(decision) ? new AuthorizationDecision(true)
            : "denied".equals(decision) ? new AuthorizationDecision(false) : null;
        AuthorizationResult r = "hostile".equals(decision) ? new HostileResult() : d;
        final Supplier<Authentication> auth = new Supplier<Authentication>() {
            @Override
            public Authentication get() {
                return new UsernamePasswordAuthenticationToken(principal, null, true);
            }
        };
        final Object object = "/secure/" + principal;
        Callable<Object> call;
        if ("check".equals(shape) || "checkViaAuthorize".equals(shape)) {
            final CheckManager m = new CheckManager(d, failure);
            final boolean viaAuthorize = "checkViaAuthorize".equals(shape);
            call = () -> viaAuthorize ? m.authorize(auth, object) : m.check(auth, object);
        } else if ("authorize".equals(shape)) {
            final AuthorizeManager m = new AuthorizeManager(r, failure);
            call = () -> m.authorize(auth, object);
        } else if ("typed".equals(shape)) {
            final AuthorizationManager m = new TypedManager(d, failure);
            call = () -> m.check(auth, object);
        } else {
            final DelegatingManager m = new DelegatingManager(new CheckManager(d, failure));
            call = () -> m.authorize(auth, object);
        }
        return run(f, failure, r, call);
    }

    /** A denial and then a grant in one outer Span (as a request denied by method security after a grant). */
    public static Map<String, Object> authorizeTwice(final String principal) {
        final Supplier<Authentication> auth = () -> new UsernamePasswordAuthenticationToken(principal, null, true);
        final CheckManager deny = new CheckManager(new AuthorizationDecision(false), null);
        final CheckManager grant = new CheckManager(new AuthorizationDecision(true), null);
        return run(flags("parent"), null, null, () -> {
            deny.check(auth, principal);
            grant.check(auth, principal);
            return null;
        });
    }

    // ---------------------------------------------------------------- tokens

    /** A decoder that fails or returns a fixed result; with a delegate, it asks the delegate instead. */
    public static final class Decoder implements JwtDecoder, OpaqueTokenIntrospector {
        final Object result;
        final RuntimeException failure;
        final Decoder delegate;

        Decoder(Object result, RuntimeException failure, Decoder delegate) {
            this.result = result;
            this.failure = failure;
            this.delegate = delegate;
        }

        @Override
        public Object decode(String token) {
            if (delegate != null) {
                return delegate.decode(token);
            }
            if (failure != null) {
                throw failure;
            }
            return result;
        }

        @Override
        public Object introspect(String token) {
            if (delegate != null) {
                return delegate.introspect(token);
            }
            if (failure != null) {
                throw failure;
            }
            return result;
        }
    }

    /** A JWT failure whose message and string form throw. */
    public static final class HostileJwtException extends BadJwtException {
        public HostileJwtException() {
            super("unused");
        }

        @Override
        public String getMessage() {
            throw new Hostile("getMessage");
        }

        @Override
        public String toString() {
            throw new Hostile("toString");
        }
    }

    static RuntimeException tokenFailure(String outcome, String message) {
        if ("BadJwtException".equals(outcome)) {
            return new BadJwtException(message);
        } else if ("JwtValidationException".equals(outcome)) {
            return new JwtValidationException(message);
        } else if ("JwtException".equals(outcome)) {
            return new JwtException(message);
        } else if ("BadOpaqueTokenException".equals(outcome)) {
            return new BadOpaqueTokenException(message);
        } else if ("OAuth2IntrospectionException".equals(outcome)) {
            return new OAuth2IntrospectionException(message);
        } else if ("IllegalStateException".equals(outcome)) {
            return new IllegalStateException(message);
        } else if ("hostile".equals(outcome)) {
            return new HostileJwtException();
        }
        return null;
    }

    /**
     * One token validation.
     *
     * @param type    {@code jwt} ({@code JwtDecoder.decode}) or {@code opaque} ({@code introspect})
     * @param outcome {@code valid} or the simple name of the exception to throw (its message is the token)
     * @param token   the token string
     */
    public static Map<String, Object> validate(String type, String outcome, final String token, String flags) {
        final List<String> f = flags(flags);
        final RuntimeException failure = tokenFailure(outcome, token);
        final Map<String, Object> claims = new HashMap<String, Object>();
        claims.put("sub", token);
        Decoder inner = new Decoder(claims, failure, null);
        final Decoder d = f.contains("nested") ? new Decoder(null, null, inner) : inner;
        final boolean jwt = "jwt".equals(type);
        return run(f, failure, claims, () -> jwt ? ((JwtDecoder) d).decode(token)
            : ((OpaqueTokenIntrospector) d).introspect(token));
    }

    // ---------------------------------------------------------------- common

    static List<String> flags(String flags) {
        return Arrays.asList(flags != null ? flags.split(",") : new String[0]);
    }

    static Map<String, Object> run(List<String> f, final Object failure, final Object expected,
                                   final Callable<Object> call) {
        final Map<String, Object> ret = new LinkedHashMap<String, Object>();
        ret.put("thrown", null);
        Runnable body = () -> {
            try {
                Object got = call.call();
                ret.put("result", got == expected);
            } catch (Exception e) {
                ret.put("thrown", e.getClass().getName());
                ret.put("sameThrown", e == failure);
            }
        };
        if (f.contains("parent")) {
            new OuterClient(new Wire() {
                @Override
                public int send(Map<String, String> headers, String url) {
                    body.run();
                    return 200;
                }
            }).execute(new HashMap<String, String>(), "http://localhost/secure", 1);
        } else {
            body.run();
        }
        return ret;
    }
}
