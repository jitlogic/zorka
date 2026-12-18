package com.jitlogic.zico.app.security;

import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** The current request's CSRF token for {@code csrfMeta.jte}, so that pages need no extra template parameter. */
public final class CsrfMeta {

    private CsrfMeta() {}

    /** The CSRF token of the request being rendered, or {@code null} without one (security disabled). */
    public static CsrfToken current() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servlet
                && servlet.getRequest().getAttribute(CsrfToken.class.getName()) instanceof CsrfToken token) {
            return token;
        }
        return null;
    }
}
