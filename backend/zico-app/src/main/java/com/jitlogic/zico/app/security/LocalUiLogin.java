package com.jitlogic.zico.app.security;

import java.util.List;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;

/** Local Mode: zico's own login page with a username/password form. */
public class LocalUiLogin implements UiLogin {

    static final String LOGIN = "/login";

    @Override
    public List<String> publicPaths() {
        return List.of(LOGIN);
    }

    @Override
    public String loginUrl() {
        return LOGIN;
    }

    @Override
    public void configure(HttpSecurity ui) throws Exception {
        ui.formLogin(form -> form
                        .loginPage(LOGIN)
                        .loginProcessingUrl(LOGIN)
                        .failureUrl(LOGIN + "?error")
                        .defaultSuccessUrl("/"))
                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .logoutSuccessUrl(LOGIN + "?logout"));
    }
}
