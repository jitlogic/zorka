package org.springframework.amqp.rabbit.connection;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.Consumer;
import com.rabbitmq.client.DeliverCallback;
import com.rabbitmq.client.Return;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.ReturnedMessage;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Fake of {@code org.springframework.amqp.rabbit.connection.PublisherCallbackChannelImpl}, with the delegation of
 * spring-rabbit: publishes go to the wrapped channel (each takes the next sequence number); {@link #processAck}
 * (the broker's basic.ack/nack, single or multiple) completes the {@code CorrelationData} future, then calls the
 * private {@code doHandleConfirm}, which calls the listener only when it is a confirm listener;
 * {@link #generateNacksForPendingAcks} (channel shutdown) sets the cause and nacks every pending confirm;
 * {@link #handle} (basic.return) finds the pending confirm by the {@code spring_returned_message_correlation} header
 * and marks it returned; {@link #expire} removes pending confirms without a confirm.
 */
public class PublisherCallbackChannelImpl implements PublisherCallbackChannel {

    public static final String RETURNED_MESSAGE_CORRELATION_KEY = "spring_returned_message_correlation";

    private static final class Pending {
        final Listener listener;
        final PendingConfirm confirm;

        Pending(Listener listener, PendingConfirm confirm) {
            this.listener = listener;
            this.confirm = confirm;
        }
    }

    private final Channel delegate;
    private final TreeMap<Long, Pending> pending = new TreeMap<Long, Pending>();
    private long nextSeq = 1;

    public PublisherCallbackChannelImpl(Channel delegate) {
        this.delegate = delegate;
    }

    @Override
    public Connection getConnection() {
        return delegate.getConnection();
    }

    @Override
    public synchronized long getNextPublishSeqNo() {
        return nextSeq;
    }

    @Override
    public synchronized void addPendingConfirm(Listener listener, long seq, PendingConfirm pendingConfirm) {
        pending.put(seq, new Pending(listener, pendingConfirm));
    }

    /** The sequence numbers of the confirms still pending. */
    public synchronized List<Long> pendingSeqs() {
        return new ArrayList<Long>(pending.keySet());
    }

    /** A basic.ack or basic.nack of the broker. */
    public void processAck(long seq, boolean ack, boolean multiple) {
        List<Pending> done = new ArrayList<Pending>();
        synchronized (this) {
            if (multiple) {
                Map<Long, Pending> head = pending.headMap(seq, true);
                done.addAll(head.values());
                head.clear();
            } else {
                Pending p = pending.remove(seq);
                if (p != null) {
                    done.add(p);
                }
            }
        }
        for (Pending p : done) {
            CorrelationData cd = p.confirm.getCorrelationData();
            if (cd != null) {
                cd.getFuture().complete(new CorrelationData.Confirm(ack, p.confirm.getCause()));
            }
            doHandleConfirm(ack, p.listener, p.confirm);
        }
    }

    /** A confirm without a pending confirm (fault injection): the private method gets a null one. */
    public void confirmNothing(boolean ack, Listener listener) {
        doHandleConfirm(ack, listener, null);
    }

    private void doHandleConfirm(boolean ack, Listener listener, PendingConfirm pendingConfirm) {
        if (listener != null && pendingConfirm != null && listener.isConfirmListener()) {
            listener.handleConfirm(pendingConfirm, ack);
        }
    }

    /** Channel shutdown: every pending confirm is nacked with the cause. */
    public void generateNacksForPendingAcks(String cause) {
        List<Long> seqs;
        synchronized (this) {
            for (Pending p : pending.values()) {
                p.confirm.setCause(cause);
            }
            seqs = new ArrayList<Long>(pending.keySet());
        }
        for (Long seq : seqs) {
            processAck(seq, false, false);
        }
    }

    /** A basic.return of the broker. */
    public void handle(Return returned) {
        if (returned == null) {
            return;
        }
        Object id = null;
        AMQP.BasicProperties props = returned.getProperties();
        if (props != null && props.getHeaders() != null) {
            id = props.getHeaders().get(RETURNED_MESSAGE_CORRELATION_KEY);
        }
        Pending found = null;
        synchronized (this) {
            for (Pending p : pending.values()) {
                CorrelationData cd = p.confirm.getCorrelationData();
                if (cd != null && id != null && id.toString().equals(cd.getId())) {
                    found = p;
                    break;
                }
            }
        }
        if (found != null) {
            found.confirm.getCorrelationData().setReturned(new ReturnedMessage(
                new Message(returned.getBody(), new MessageProperties()), returned.getReplyCode(),
                returned.getReplyText(), returned.getExchange(), returned.getRoutingKey()));
            found.confirm.setReturned(true);
            found.listener.handleReturn(returned);
        }
    }

    /** Removes the pending confirms of the listener older than the cutoff, without a confirm. */
    public synchronized List<PendingConfirm> expire(Listener listener, long cutoffTime) {
        List<PendingConfirm> ret = new ArrayList<PendingConfirm>();
        for (java.util.Iterator<Pending> it = pending.values().iterator(); it.hasNext(); ) {
            Pending p = it.next();
            if (p.listener == listener && p.confirm.getTimestamp() < cutoffTime) {
                ret.add(p.confirm);
                it.remove();
            }
        }
        return ret;
    }

    private synchronized void published() {
        nextSeq++;
    }

    @Override
    public void basicPublish(String exchange, String routingKey, AMQP.BasicProperties props, byte[] body)
        throws IOException {
        basicPublish(exchange, routingKey, false, false, props, body);
    }

    @Override
    public void basicPublish(String exchange, String routingKey, boolean mandatory, AMQP.BasicProperties props,
                             byte[] body) throws IOException {
        basicPublish(exchange, routingKey, mandatory, false, props, body);
    }

    @Override
    public void basicPublish(String exchange, String routingKey, boolean mandatory, boolean immediate,
                             AMQP.BasicProperties props, byte[] body) throws IOException {
        published();
        delegate.basicPublish(exchange, routingKey, mandatory, immediate, props, body);
    }

    @Override
    public String basicConsume(String queue, boolean autoAck, Consumer callback) throws IOException {
        return delegate.basicConsume(queue, autoAck, callback);
    }

    @Override
    public String basicConsume(String queue, boolean autoAck, DeliverCallback deliverCallback) throws IOException {
        return delegate.basicConsume(queue, autoAck, deliverCallback);
    }
}
