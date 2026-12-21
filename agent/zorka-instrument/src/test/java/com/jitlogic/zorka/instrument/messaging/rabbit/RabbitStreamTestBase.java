package com.jitlogic.zorka.instrument.messaging.rabbit;

import java.util.Map;

/** Calls into {@code com.example.rabbitapp.RabbitStreamScenarios}. */
public abstract class RabbitStreamTestBase extends RabbitTestBase {

    protected static final String APP_STREAM = "com.example.rabbitapp.RabbitStreamScenarios";

    @SuppressWarnings("unchecked")
    protected Map<String, Object> publish(Map<String, Object> opts) {
        return (Map<String, Object>) app.call(APP_STREAM, "publish", opts);
    }

    @SuppressWarnings("unchecked")
    protected Map<String, Object> consume(Map<String, Object> opts) {
        return (Map<String, Object>) app.call(APP_STREAM, "consume", opts);
    }
}
