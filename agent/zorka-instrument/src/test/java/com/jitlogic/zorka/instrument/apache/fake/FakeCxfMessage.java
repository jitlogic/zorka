package com.jitlogic.zorka.instrument.apache.fake;

import java.util.HashMap;
import java.util.Map;

/**
 * Stands in for a CXF server {@code Message}: a map that has an exchange, whose in-message is another map.
 */
public class FakeCxfMessage extends HashMap<String, Object> {

    /** {@code Exchange}: holds the in-message. */
    public static class Exchange {
        private final Map<String, Object> in;

        Exchange(Map<String, Object> in) {
            this.in = in;
        }

        public Map<String, Object> getInMessage() {
            return in;
        }
    }

    private Exchange exchange;

    /** Sets the in-message of the exchange of this message. */
    public FakeCxfMessage in(Map<String, Object> in) {
        this.exchange = new Exchange(in);
        return this;
    }

    public Exchange getExchange() {
        return exchange;
    }
}
