package org.springframework.http.client;

import java.io.IOException;
import java.net.URI;
import java.util.Iterator;

/**
 * Test fixture shaped as Spring's {@code InterceptingClientHttpRequest}: {@code execute()} (declared here) calls
 * {@code execute()} of the delegate request, which shares its headers. With an execution, it goes through
 * {@code executeInternal} (Spring's method running the interceptor chain) and the execution, which gets the delegate
 * as the request to send. The three executions stand for the end of Spring's chain: up to Framework 6.2 an object that
 * calls the next interceptor while there is one, under either of two class names, from 7 one that only sends.
 */
public class InterceptingClientHttpRequest implements ClientHttpRequest {

    private final ClientHttpRequest delegate;
    private final URI uri;
    private final String method;
    private final ClientHttpRequestExecution execution;

    public InterceptingClientHttpRequest(ClientHttpRequest delegate, String uri, String method) {
        this(delegate, uri, method, null);
    }

    public InterceptingClientHttpRequest(ClientHttpRequest delegate, String uri, String method,
                                         ClientHttpRequestExecution execution) {
        this.delegate = delegate;
        this.uri = URI.create(uri);
        this.method = method;
        this.execution = execution;
    }

    @Override
    public Object execute() throws IOException {
        return execution != null ? executeInternal(delegate.getHeaders(), new byte[0]) : delegate.execute();
    }

    protected final Object executeInternal(Object headers, byte[] bufferedOutput) throws IOException {
        return execution.execute(delegate, bufferedOutput);
    }

    /** Framework 3.1.0 to 3.2.15, 4.0.0 to 4.1.8 and 4.2.0 to 4.2.3. */
    public static class RequestExecution implements ClientHttpRequestExecution {

        private final Iterator<ClientHttpRequestInterceptor> iterator;

        public RequestExecution(Iterator<ClientHttpRequestInterceptor> iterator) {
            this.iterator = iterator;
        }

        @Override
        public Object execute(Object request, byte[] body) throws IOException {
            return iterator.hasNext() ? iterator.next().intercept(request, body, this)
                : ((ClientHttpRequest) request).execute();
        }
    }

    /** Framework 3.2.16 to 3.2.18, 4.1.9 and 4.2.4 to 6.2. */
    public static class InterceptingRequestExecution implements ClientHttpRequestExecution {

        private final Iterator<ClientHttpRequestInterceptor> iterator;

        public InterceptingRequestExecution(Iterator<ClientHttpRequestInterceptor> iterator) {
            this.iterator = iterator;
        }

        @Override
        public Object execute(Object request, byte[] body) throws IOException {
            return iterator.hasNext() ? iterator.next().intercept(request, body, this)
                : ((ClientHttpRequest) request).execute();
        }
    }

    /** Framework 7. */
    public static class EndOfChainRequestExecution implements ClientHttpRequestExecution {

        @Override
        public Object execute(Object request, byte[] body) throws IOException {
            return ((ClientHttpRequest) request).execute();
        }
    }

    @Override
    public Object getHeaders() {
        return delegate.getHeaders();
    }

    @Override
    public Object getMethod() {
        return method;
    }

    @Override
    public Object getURI() {
        return uri;
    }
}
