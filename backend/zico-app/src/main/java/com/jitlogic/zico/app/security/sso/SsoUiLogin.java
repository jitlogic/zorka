package com.jitlogic.zico.app.security.sso;

import com.jitlogic.zico.app.security.UiLogin;
import java.util.List;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;

/**
 * SSO Mode: console users sign in through the single OAuth2/OIDC registration; there is no login page, so the
 * entry point sends browsers straight to {@code /oauth2/authorization/<id>}.
 */
public class SsoUiLogin implements UiLogin {

    static final String SIGNED_OUT = "/signed-out";
    static final String NO_ACCESS = "/no-access";

    private final String loginUrl;
    private final ClientRegistrationRepository registrations;

    /**
     * @param registrationId the single configured registration
     * @param registrations  Boot's repository of that registration, for the provider's {@code end_session_endpoint}
     */
    public SsoUiLogin(String registrationId, ClientRegistrationRepository registrations) {
        this.loginUrl = "/oauth2/authorization/" + registrationId;
        this.registrations = registrations;
    }

    @Override
    public List<String> publicPaths() {
        return List.of(SIGNED_OUT, NO_ACCESS);
    }

    @Override
    public String loginUrl() {
        return loginUrl;
    }

    /**
     * {@code oauth2Login} without a login page; access denied → {@code /no-access}; {@code POST /logout} ends the
     * session and, when the provider has an {@code end_session_endpoint} (OIDC), the provider session, which then
     * returns to {@code /signed-out}; otherwise {@code /signed-out} directly.
     */
    @Override
    public void configure(HttpSecurity ui) throws Exception {
        OidcClientInitiatedLogoutSuccessHandler logoutSuccess =
                new OidcClientInitiatedLogoutSuccessHandler(registrations);
        logoutSuccess.setPostLogoutRedirectUri("{baseUrl}" + SIGNED_OUT);
        logoutSuccess.setDefaultTargetUrl(SIGNED_OUT);
        ui.oauth2Login(login -> login
                        .loginPage(loginUrl)
                        // a failing provider must not loop back into the login
                        .failureUrl(SIGNED_OUT + "?error"))
                .exceptionHandling(e -> e.accessDeniedPage(NO_ACCESS))
                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .logoutSuccessHandler(logoutSuccess));
    }
}
