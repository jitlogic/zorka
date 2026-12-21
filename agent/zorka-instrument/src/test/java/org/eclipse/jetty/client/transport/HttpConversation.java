package org.eclipse.jetty.client.transport;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/** Test stand-in for Jetty 12's {@code HttpConversation}: attributes (the redirect counter) and the
 * exchanges sent so far (Jetty's {@code HttpDestination} adds one per sent request). */
public class HttpConversation {
    private final Map<String, Object> attributes = new HashMap<String, Object>();
    private final Deque<Object> exchanges = new ArrayDeque<Object>();

    public Deque<Object> getExchanges() {
        return exchanges;
    }

    public Object getAttribute(String name) {
        return attributes.get(name);
    }

    public void setAttribute(String name, Object value) {
        attributes.put(name, value);
    }
}
