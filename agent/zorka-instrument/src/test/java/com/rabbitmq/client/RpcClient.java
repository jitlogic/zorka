package com.rabbitmq.client;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Fake of {@code com.rabbitmq.client.RpcClient}: its reply consumer ({@code RpcClient$1}) only enqueues. */
public class RpcClient {

    public final List<byte[]> replies = new ArrayList<byte[]>();

    public Consumer consumer(Channel channel) {
        return new DefaultConsumer(channel) {
            @Override
            public void handleDelivery(String consumerTag, Envelope envelope, AMQP.BasicProperties properties,
                                       byte[] body) throws IOException {
                replies.add(body);
            }
        };
    }
}
