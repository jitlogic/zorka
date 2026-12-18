package com.jitlogic.zico.app.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.DefaultRedirectStrategy;
import org.springframework.security.web.RedirectStrategy;

/**
 * Sends unauthenticated UI requests to the login URL: browsers get a 302; htmx requests ({@code HX-Request: true})
 * get a 401 with an empty body and {@code HX-Redirect}, because {@code fetch} would follow a 302 into the swap
 * target instead of navigating.
 */
public final class HtmxAwareEntryPoint implements AuthenticationEntryPoint {

    private final String loginUrl;
    private final RedirectStrategy redirects = new DefaultRedirectStrategy();

    /** @param loginUrl login URL relative to the context path, e.g. {@code /login} */
    public HtmxAwareEntryPoint(String loginUrl) {
        this.loginUrl = loginUrl;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException e)
            throws IOException {
        if (isHtmx(request)) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setHeader("HX-Redirect", request.getContextPath() + loginUrl);
            response.setContentLength(0);
        } else {
            redirects.sendRedirect(request, response, loginUrl);
        }
    }

    static boolean isHtmx(HttpServletRequest request) {
        return "true".equalsIgnoreCase(request.getHeader("HX-Request"));
    }
}
