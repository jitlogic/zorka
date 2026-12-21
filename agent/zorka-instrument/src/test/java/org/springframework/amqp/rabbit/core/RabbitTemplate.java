package org.springframework.amqp.rabbit.core;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Return;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.connection.PendingConfirm;
import org.springframework.amqp.rabbit.connection.PublisherCallbackChannel;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * Fake of {@code org.springframework.amqp.rabbit.core.RabbitTemplate} with spring-rabbit's delegation: every
 * {@code send}/{@code convertAndSend} funnels into {@code send(String, String, Message, CorrelationData)}, which gets
 * a channel through {@code execute} (where a broker that is down fails) and calls {@code doSend}; the request/reply
 * path calls {@code doSend} directly. {@code doSend} applies the null-safe exchange and routing key, the
 * before-publish post-processor, {@code setupConfirm} (a {@code PublisherCallbackChannel} gets a pending confirm and
 * the message the correlation header) and calls {@code sendToRabbit}, which converts the properties and publishes.
 * The template is the channel's listener: {@code handleConfirm} only calls the confirm callback.
 */
public class RabbitTemplate implements PublisherCallbackChannel.Listener {

    private volatile String exchange = "";
    private volatile String routingKey = "";
    private final Channel channel;
    public volatile boolean brokerDown;
    /** Writes into the message before {@code sendToRabbit}, as a post-processor or an observation would. */
    public volatile java.util.function.Consumer<Message> beforePublish;
    /** The application's {@code ConfirmCallback}: correlation data, ack, cause. */
    public volatile ConfirmCallback confirmCallback;
    /** Returned messages the template got. */
    public final java.util.List<Return> returns = new java.util.concurrent.CopyOnWriteArrayList<Return>();

    /** Fake of {@code RabbitTemplate.ConfirmCallback}. */
    public interface ConfirmCallback {
        void confirm(CorrelationData correlationData, boolean ack, String cause);
    }

    public RabbitTemplate(Channel channel) {
        this.channel = channel;
    }

    public void setExchange(String exchange) {
        this.exchange = exchange;
    }

    public void setRoutingKey(String routingKey) {
        this.routingKey = routingKey;
    }

    public void send(Message message) {
        send(exchange, routingKey, message);
    }

    public void send(String exchange, String routingKey, Message message) {
        send(exchange, routingKey, message, null);
    }

    public void send(final String exchange, final String routingKey, final Message message,
                     final CorrelationData correlationData) {
        execute(ch -> {
            doSend(ch, exchange, routingKey, message, false, correlationData);
            return null;
        });
    }

    /** Request/reply: publishes through {@code doSend} without {@code send}. */
    public void sendAndReceive(String exchange, String routingKey, Message message) {
        execute(ch -> {
            message.getMessageProperties().setReplyTo("amq.rabbitmq.reply-to");
            doSend(ch, exchange, routingKey, message, false, null);
            return null;
        });
    }

    public <T> T execute(Function<Channel, T> action) {
        if (brokerDown) {
            throw new AmqpConnectException("java.net.ConnectException: Connection refused");
        }
        return action.apply(channel);
    }

    public void doSend(Channel channel, String exchangeArg, String routingKeyArg, Message message,
                       boolean mandatory, CorrelationData correlationData) {
        String ex = exchangeArg != null ? exchangeArg : exchange;
        String rk = routingKeyArg != null ? routingKeyArg : routingKey;
        if (beforePublish != null) {
            beforePublish.accept(message);
        }
        setupConfirm(channel, message, correlationData);
        try {
            sendToRabbit(channel, ex, rk, mandatory, message);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private void setupConfirm(Channel channel, Message message, CorrelationData correlationData) {
        if (channel instanceof PublisherCallbackChannel) {
            PublisherCallbackChannel pcc = (PublisherCallbackChannel) channel;
            long seq = pcc.getNextPublishSeqNo();
            pcc.addPendingConfirm(this, seq, new PendingConfirm(correlationData, System.currentTimeMillis()));
            if (correlationData != null && correlationData.getId() != null) {
                message.getMessageProperties().setHeader("spring_returned_message_correlation",
                    correlationData.getId());
            }
        }
    }

    @Override
    public void handleConfirm(PendingConfirm pendingConfirm, boolean ack) {
        ConfirmCallback cb = confirmCallback;
        if (cb != null) {
            cb.confirm(pendingConfirm.getCorrelationData(), ack, pendingConfirm.getCause());
        }
    }

    @Override
    public void handleReturn(Return returned) {
        returns.add(returned);
    }

    @Override
    public boolean isConfirmListener() {
        return confirmCallback != null;
    }

    protected void sendToRabbit(Channel channel, String exchange, String routingKey, boolean mandatory,
                                Message message) throws IOException {
        MessageProperties p = message.getMessageProperties();
        Map<String, Object> headers = new HashMap<String, Object>(p.getHeaders());
        AMQP.BasicProperties props = new AMQP.BasicProperties(headers, p.getMessageId(), p.getCorrelationId(),
            p.getReplyTo());
        channel.basicPublish(exchange, routingKey, mandatory, props, (byte[]) message.getBody());
    }
}
