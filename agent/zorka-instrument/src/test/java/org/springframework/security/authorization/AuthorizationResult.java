package org.springframework.security.authorization;

/** Fake of Spring Security's authorization result (6.4+). */
public interface AuthorizationResult {

    boolean isGranted();
}
