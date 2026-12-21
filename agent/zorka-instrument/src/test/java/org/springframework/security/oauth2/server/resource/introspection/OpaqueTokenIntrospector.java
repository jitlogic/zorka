package org.springframework.security.oauth2.server.resource.introspection;

/** Fake of Spring Security's opaque token introspector. */
public interface OpaqueTokenIntrospector {

    Object introspect(String token);
}
