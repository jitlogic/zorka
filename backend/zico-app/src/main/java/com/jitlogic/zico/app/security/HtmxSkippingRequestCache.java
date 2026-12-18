package com.jitlogic.zico.app.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.security.web.savedrequest.SavedRequest;

/**
 * The request cache Spring Security builds for a chain (which already skips non-GET and background requests such as
 * {@code /favicon.*}, {@code /.well-known/...}, XHR, JSON and event streams), plus: htmx requests are never saved,
 * so after login the user never lands on a fragment.
 */
final class HtmxSkippingRequestCache implements RequestCache {

    private final RequestCache delegate;

    HtmxSkippingRequestCache(RequestCache delegate) {
        this.delegate = delegate;
    }

    @Override
    public void saveRequest(HttpServletRequest request, HttpServletResponse response) {
        if (!HtmxAwareEntryPoint.isHtmx(request)) {
            delegate.saveRequest(request, response);
        }
    }

    @Override
    public SavedRequest getRequest(HttpServletRequest request, HttpServletResponse response) {
        return delegate.getRequest(request, response);
    }

    @Override
    public HttpServletRequest getMatchingRequest(HttpServletRequest request, HttpServletResponse response) {
        return delegate.getMatchingRequest(request, response);
    }

    @Override
    public void removeRequest(HttpServletRequest request, HttpServletResponse response) {
        delegate.removeRequest(request, response);
    }

    /**
     * Wraps the chain's shared {@link RequestCache}. Runs in {@code init}, after {@code RequestCacheConfigurer.init}
     * has shared Spring's default cache and before any configurer reads it in {@code configure}.
     */
    static final class Configurer extends AbstractHttpConfigurer<Configurer, HttpSecurity> {

        @Override
        public void init(HttpSecurity http) {
            RequestCache cache = http.getSharedObject(RequestCache.class);
            if (cache == null) {
                throw new IllegalStateException("No RequestCache shared yet; apply this after requestCache()");
            }
            http.setSharedObject(RequestCache.class, new HtmxSkippingRequestCache(cache));
        }
    }
}
