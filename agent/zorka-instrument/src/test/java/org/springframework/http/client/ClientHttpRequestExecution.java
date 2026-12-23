package org.springframework.http.client;

import java.io.IOException;

/** Test stub of Spring's {@code ClientHttpRequestExecution}: the next step of an interceptor chain. */
public interface ClientHttpRequestExecution {

    Object execute(Object request, byte[] body) throws IOException;
}
