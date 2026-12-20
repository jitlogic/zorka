package io.undertow.servlet.spec;

/**
 * Test stub under Undertow's name ({@code UNDERTOW_ASYNC_START} hooks {@code startAsync}): the servlet request of an
 * exchange.
 */
public class HttpServletRequestImpl {

    private final Object exchange;

    public HttpServletRequestImpl(Object exchange) {
        this.exchange = exchange;
    }

    public Object getExchange() {
        return exchange;
    }

    public Object startAsync() {
        return null;
    }
}
