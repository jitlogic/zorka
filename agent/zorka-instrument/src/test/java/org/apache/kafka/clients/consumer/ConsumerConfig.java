package org.apache.kafka.clients.consumer;

import org.apache.kafka.common.config.AbstractConfig;

import java.util.Map;

/** The consumer configuration ({@code group.id} among its values). */
public class ConsumerConfig extends AbstractConfig {

    public ConsumerConfig(Map<String, ?> values) {
        super(values);
    }
}
