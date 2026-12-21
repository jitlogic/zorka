/**
 * Fakes of the two message classes of the stream-client's default codecs, which are not public in the client
 * either: {@code QpidProtonCodec$QpidProtonAmqpMessageWrapper} (0.8.0 to 1.6.0: a private final field
 * {@code message} holding the proton message that is encoded; its {@code getApplicationProperties()} returns a lazy
 * copy) and {@code WrapperMessageBuilder$SimpleMessage} (1.12.0: {@code getApplicationProperties()} returns the
 * map that is encoded). The tests build them through the public factories of the outer classes.
 */
package com.rabbitmq.stream.codec;
