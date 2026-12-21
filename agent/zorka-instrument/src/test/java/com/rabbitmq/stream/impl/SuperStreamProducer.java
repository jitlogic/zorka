package com.rabbitmq.stream.impl;

import com.rabbitmq.stream.ConfirmationHandler;
import com.rabbitmq.stream.Message;
import com.rabbitmq.stream.Producer;

import java.util.List;

/** A producer of a super stream: routes each message to the {@link StreamProducer} of a partition. */
public class SuperStreamProducer implements Producer {

    private final String superStream;
    private final List<StreamProducer> partitions;
    private int next;

    public SuperStreamProducer(String superStream, List<StreamProducer> partitions) {
        this.superStream = superStream;
        this.partitions = partitions;
    }

    @Override
    public void send(Message message, ConfirmationHandler confirmationHandler) {
        partitions.get(next++ % partitions.size()).send(message, confirmationHandler);
    }

    public String superStreamName() {
        return superStream;
    }
}
