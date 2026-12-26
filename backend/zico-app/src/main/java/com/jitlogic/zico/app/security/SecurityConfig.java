package com.jitlogic.zico.app.security;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.access.hierarchicalroles.RoleHierarchyImpl;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.savedrequest.NullRequestCache;

/**
 * Spring Security setup: local users, roles and either the three ordered filter chains ({@code /agent/**},
 * {@code /api/**}, UI) or, with {@code zico.security.enabled=false}, a single permit-all chain.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ZicoSecurityProperties.class)
public class SecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    /** UI paths open to everyone, besides {@link UiLogin#publicPaths()}. */
    static final String[] UI_PUBLIC = {
        "/actuator/health", "/actuator/health/**", "/actuator/prometheus", "/error",
        "/zico/js/htmx.min.js", "/css/**", "/js/**", "/favicon.ico"
    };

    @Bean
    SecurityMode securityMode(Environment env) {
        SecurityMode mode = SecurityMode.of(env);
        log.info("Security mode: {}", mode);
        return mode;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    RoleHierarchy roleHierarchy() {
        return RoleHierarchyImpl.withDefaultRolePrefix().role("ADMIN").implies("USER").build();
    }

    /** Local users; present in every mode so that Spring Boot's generated-password user never appears. */
    @Bean
    UserDetailsService userDetailsService(ZicoSecurityProperties properties, SecurityMode mode,
            PasswordEncoder encoder) {
        LocalUsers users = LocalUsers.build(properties.getUsers(), mode, encoder);
        if (users.generatedPassword() != null) {
            log.warn("No zico.security.users configured: generated local user '{}' (ADMIN) with password {}; "
                    + "set zico.security.users to replace it.", LocalUsers.ADMIN, users.generatedPassword());
        }
        return new InMemoryUserDetailsManager(users.users());
    }

    /** Local and SSO Mode: three chains, the first matching one wins. */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnSecurityMode({SecurityMode.LOCAL, SecurityMode.SSO})
    static class Enabled {

        @Bean
        @Order(1)
        SecurityFilterChain agentChain(HttpSecurity http) throws Exception {
            return http.securityMatcher("/agent/**")
                    .authorizeHttpRequests(a -> a.anyRequest().permitAll())
                    .csrf(c -> c.disable())
                    .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                    .requestCache(c -> c.requestCache(new NullRequestCache()))
                    .build();
        }

        @Bean
        @Order(2)
        SecurityFilterChain apiChain(HttpSecurity http) throws Exception {
            return http.securityMatcher("/api/**")
                    .authorizeHttpRequests(a -> a
                            .requestMatchers("/api/admin/**").hasRole("ADMIN")
                            .anyRequest().hasRole("USER"))
                    .httpBasic(b -> b.realmName("zico"))
                    .csrf(c -> c.disable())
                    .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                    .requestCache(c -> c.requestCache(new NullRequestCache()))
                    .build();
        }

        @Bean
        @Order(3)
        SecurityFilterChain uiChain(HttpSecurity http, ObjectProvider<UiLogin> uiLogins) throws Exception {
            UiLogin uiLogin = uiLogins.getIfAvailable(LocalUiLogin::new);
            List<String> loginPaths = uiLogin.publicPaths();
            http.authorizeHttpRequests(a -> {
                        a.requestMatchers(UI_PUBLIC).permitAll();
                        if (!loginPaths.isEmpty()) {
                            a.requestMatchers(loginPaths.toArray(String[]::new)).permitAll();
                        }
                        a.requestMatchers("/actuator/**").hasRole("ADMIN");
                        a.anyRequest().hasRole("USER");
                    })
                    .exceptionHandling(e -> e.authenticationEntryPoint(new HtmxAwareEntryPoint(uiLogin.loginUrl())))
                    .with(new HtmxSkippingRequestCache.Configurer(), c -> { });
            uiLogin.configure(http);
            return http.build();
        }
    }

    /** {@code zico.security.enabled=false}: one chain that permits everything. */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnSecurityMode(SecurityMode.DISABLED)
    static class Disabled {

        @Bean
        SecurityFilterChain permitAllChain(HttpSecurity http) throws Exception {
            log.warn("Security disabled (zico.security.enabled=false): every request is permitted without login");
            return http.authorizeHttpRequests(a -> a.anyRequest().permitAll())
                    .csrf(c -> c.disable())
                    .logout(l -> l.disable())
                    .requestCache(c -> c.requestCache(new NullRequestCache()))
                    .build();
        }
    }
}
