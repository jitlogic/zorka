package org.springframework.http.client;

import com.jitlogic.zorka.instrument.test.support.InjectedFault;

/**
 * Test stub under Spring's name ({@code SPRING_WEB_HTTP_CLIENT} hooks {@code execute}). Every getter the agent reads
 * throws, so the Probe fails; {@code execute} returns {@link #RESULT}.
 */
public class AbstractClientHttpRequest implements ClientHttpRequest {

    public static final String RESULT = "response";

    public Object getHeaders() {
        throw new InjectedFault("AbstractClientHttpRequest.getHeaders");
    }

    public Object getMethod() {
        throw new InjectedFault("AbstractClientHttpRequest.getMethod");
    }

    public Object getURI() {
        throw new InjectedFault("AbstractClientHttpRequest.getURI");
    }

    public Object execute() {
        return RESULT;
    }
}
