package com.jitlogic.zico.app.security.sso;

import com.jitlogic.zico.app.security.ConditionalOnSecurityMode;
import com.jitlogic.zico.app.security.SecurityMode;
import com.jitlogic.zico.app.security.UiLogin;
import com.jitlogic.zico.app.security.ZicoSecurityProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;

/**
 * SSO Mode beans: the UI login through the single registration and the role mapping, which
 * {@code oauth2Login} picks up as the {@code GrantedAuthoritiesMapper} bean.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnSecurityMode(SecurityMode.SSO)
public class SsoConfiguration {

    @Bean
    RoleRules roleRules(ZicoSecurityProperties properties, Environment env) {
        return new RoleRules(properties.getOauth2(), registrationId(env));
    }

    @Bean
    UiLogin ssoUiLogin(Environment env, ClientRegistrationRepository registrations) {
        return new SsoUiLogin(registrationId(env), registrations);
    }

    private static String registrationId(Environment env) {
        return SecurityMode.registrationIds(env).get(0);
    }
}
