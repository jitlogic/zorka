/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.messaging.kafka;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;

/**
 * Kafka (Module {@code messaging/kafka}, Probe Group {@code kafka}): the kafka-clients producer and consumer
 * ({@link KafkaClientProbes}), the consumer lag and rebalance counts read from the clients' own registries
 * ({@link KafkaLagProbes}), reactor-kafka's receiver ({@link ReactorKafkaProbes}) and the spring-kafka listener
 * containers ({@link SpringKafkaProbes}). Each Probe class of the group is registered here; the shared messaging
 * metrics are declared once, on the group.
 */
public class KafkaModule extends AgentModule {

    /** Probe Group of the Kafka Probes ({@code kafka.instrument}). */
    public static final String GROUP = "kafka";

    final KafkaClientProbes client;
    final KafkaLagProbes lag;
    final ReactorKafkaProbes reactor;
    final KafkaReplyTopics replyTopics = new KafkaReplyTopics();
    final SpringKafkaProbes spring;

    public KafkaModule(ModuleContext ctx) {
        super(ctx);
        ProbeGroup group = ctx.group(GROUP);
        MessagingMetrics mm = MessagingMetrics.declare(group.metrics());
        client = new KafkaClientProbes(ctx, group, mm, replyTopics);
        client.register();
        lag = new KafkaLagProbes(ctx, group, replyTopics);
        lag.register();
        reactor = new ReactorKafkaProbes(ctx, group, mm);
        reactor.register();
        spring = new SpringKafkaProbes(ctx, group, mm, replyTopics);
        spring.register();
    }
}
