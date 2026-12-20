package org.springframework.http.client;

/** Test stub of Spring's {@code ClientHttpRequest}: {@code SPRING_WEB_HTTP_CLIENT} hooks {@code execute()} of implementors. */
public interface ClientHttpRequest {

    Object execute() throws java.io.IOException;

    Object getHeaders();

    Object getMethod();

    Object getURI();
}
