package com.jitlogic.zico.app.security;

import java.util.List;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;

/**
 * How console users sign in: the seam between the UI filter chain and the login mechanism. {@link SecurityConfig}
 * uses the {@code UiLogin} bean if there is one (SSO Mode), else {@link LocalUiLogin}.
 */
public interface UiLogin {

    /** Paths of the UI chain that need no authentication (login page, provider callbacks, ...). */
    List<String> publicPaths();

    /** Where unauthenticated browser requests are sent; relative to the context path. */
    String loginUrl();

    /** Configures login, logout and access-denied handling of the UI chain. */
    void configure(HttpSecurity ui) throws Exception;
}
