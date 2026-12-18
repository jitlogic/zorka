package com.jitlogic.zico.app.security;

import java.util.List;
import java.util.TreeSet;
import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.boot.context.properties.source.ConfigurationPropertySource;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.context.properties.source.IterableConfigurationPropertySource;
import org.springframework.core.env.Environment;

/** How the console and the API authenticate, derived from configuration alone. */
public enum SecurityMode {

    /** {@code zico.security.enabled=false}: everything is permitted. */
    DISABLED,
    /** Local users and zico's login page. */
    LOCAL,
    /** A single OAuth2/OIDC registration signs console users in; local users only for {@code /api/**}. */
    SSO;

    private static final ConfigurationPropertyName REGISTRATIONS =
            ConfigurationPropertyName.of("spring.security.oauth2.client.registration");

    /**
     * {@link #DISABLED} if {@code zico.security.enabled=false}; else {@link #SSO} if any key exists under
     * {@code spring.security.oauth2.client.registration}; else {@link #LOCAL}.
     *
     * @throws IllegalStateException when security is enabled and more than one registration is configured
     */
    public static SecurityMode of(Environment env) {
        if (!env.getProperty("zico.security.enabled", Boolean.class, true)) {
            return DISABLED;
        }
        List<String> ids = registrationIds(env);
        if (ids.size() > 1) {
            throw new IllegalStateException("zico supports exactly one OAuth2 registration under "
                    + "spring.security.oauth2.client.registration; found " + ids.size() + ": "
                    + String.join(", ", ids));
        }
        return ids.isEmpty() ? LOCAL : SSO;
    }

    /** Registration ids under {@code spring.security.oauth2.client.registration}, distinct and sorted. */
    public static List<String> registrationIds(Environment env) {
        TreeSet<String> ids = new TreeSet<>();
        int index = REGISTRATIONS.getNumberOfElements();
        for (ConfigurationPropertySource source : ConfigurationPropertySources.get(env)) {
            if (source instanceof IterableConfigurationPropertySource iterable) {
                iterable.filter(REGISTRATIONS::isAncestorOf).stream()
                        .filter(name -> name.getNumberOfElements() > index)
                        .forEach(name -> ids.add(name.getElement(index, ConfigurationPropertyName.Form.UNIFORM)));
            }
        }
        return List.copyOf(ids);
    }
}
