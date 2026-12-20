package io.undertow.servlet.spec;

/**
 * Test stub under Undertow's name ({@code UNDERTOW_ASYNC_ABORT} hooks {@code write} and {@code flush}): the response
 * stream of an exchange, reached as Undertow's through its {@code servletRequestContext}.
 */
public class ServletOutputStreamImpl {

    /** As Undertow's {@code ServletRequestContext}: {@code getExchange()}. Not instrumented. */
    public static class Context {
        private final Object exchange;

        public Context(Object exchange) {
            this.exchange = exchange;
        }

        public Object getExchange() {
            return exchange;
        }
    }

    private final Context servletRequestContext;

    public ServletOutputStreamImpl(Object exchange) {
        this.servletRequestContext = new Context(exchange);
    }

    private java.io.IOException failure;

    /** The next write fails with {@code failure}. */
    public void failWith(java.io.IOException failure) {
        this.failure = failure;
    }

    public void write(byte[] b, int off, int len) throws java.io.IOException {
        if (failure != null) {
            throw failure;
        }
    }

    public void flush() throws java.io.IOException {
        write(new byte[0], 0, 0);
    }
}
