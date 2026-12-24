package com.example.hystrixapp;

import com.netflix.hystrix.HystrixCommand;

import java.util.concurrent.Callable;

/** An application over the Hystrix fake. */
public final class HystrixScenarios {

    private HystrixScenarios() {
    }

    /** Executes the command {@code loadOrder} of the group {@code orders}; {@code fallback} null for none. */
    public static Object execute(Callable<Object> body, boolean open, boolean full, Object fallback) {
        return new HystrixCommand<Object>("orders", "loadOrder", open, full) {
            @Override
            protected Object run() throws Exception {
                return body.call();
            }

            @Override
            protected Object getFallback() {
                return fallback;
            }
        }.execute();
    }
}
