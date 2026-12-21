package com.rabbitmq.stream;

/** The AMQP properties of a stream message. */
public interface Properties {

    Object getMessageId();
}
