package org.springframework.http.client;

import java.io.IOException;

/** Test stub of Spring's {@code ClientHttpRequestInterceptor}; not instrumented. */
public interface ClientHttpRequestInterceptor {

    Object intercept(Object request, byte[] body, ClientHttpRequestExecution execution) throws IOException;
}
