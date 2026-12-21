package com.jitlogic.zorka.instrument.messaging.kafka;

import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.Before;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Base of the spring-kafka tests: the {@link KafkaTestBase} agent with Module {@code messaging/kafka}, over the
 * spring-kafka and kafka-clients fakes, driven through {@code SpringKafkaScenarios}.
 */
public abstract class SpringKafkaTestBase extends KafkaTestBase {

    protected static final String SPRING_APP = "com.example.springkafkaapp.SpringKafkaScenarios";
    protected static final String PROCESS = "messaging.process.duration";
    protected static final String FAILED = "messaging.kafka.listener.failed_attempts";
    protected static final String DLT = "messaging.kafka.dlt.messages";
    protected static final String BOOM = "java.lang.IllegalStateException";
    protected static final String GROUP = "billing";

    @Before
    public void startSpringApp() {
        app = new TransformingLoader(f.agent(), "org.apache.kafka.", "org.springframework.kafka.",
            "com.example.springkafkaapp.");
    }

    /** One scenario of {@code SpringKafkaScenarios} with options from key-value pairs. */
    @SuppressWarnings("unchecked")
    protected Map<String, Object> spring(String scenario, Object... kv) {
        Map<String, Object> opts = new LinkedHashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) {
            opts.put((String) kv[i], kv[i + 1]);
        }
        return (Map<String, Object>) app.call(SPRING_APP, scenario, opts);
    }

    protected boolean slotActive() {
        return f.module(KafkaModule.class).spring.slotActive();
    }

    protected KafkaReplyTopics replies() {
        return replyTopics();
    }
}
