package com.jitlogic.zorka.instrument.apache.fake;

/** Stands in for a Camel {@code Exchange}: {@code getContext().getName()} and {@code getFromRouteId()}. */
public class FakeCamelExchange {

    public Context getContext() {
        return new Context();
    }

    public String getFromRouteId() {
        return "orders-route";
    }

    /** Stands in for the {@code CamelContext}. */
    public static class Context {
        public String getName() {
            return "camel-1";
        }
    }
}
