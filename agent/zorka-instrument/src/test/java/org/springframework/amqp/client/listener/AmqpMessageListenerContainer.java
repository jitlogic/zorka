package org.springframework.amqp.client.listener;

import org.apache.qpid.protonj2.client.Delivery;
import org.apache.qpid.protonj2.client.DeliveryState;
import org.apache.qpid.protonj2.client.Receiver;
import org.springframework.amqp.client.ProtonUtils;
import org.springframework.amqp.core.AmqpAcknowledgment;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageListener;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Fake of {@code AmqpMessageListenerContainer}: {@link #poll} stands for {@code AmqpConsumer.run()} (a pull with
 * {@code receive(long, TimeUnit)} outside any trace, then the private {@code doInvokeListener}, whose branches are
 * those of spring-amqp-client 4.1.4/4.2.1).
 */
public class AmqpMessageListenerContainer {

    private MessageListener messageListener;
    private MessageListener proxy;
    private boolean autoAccept = true;
    private volatile Delivery last;

    public void setupMessageListener(MessageListener listener) {
        this.messageListener = listener;
        this.proxy = listener;
    }

    public void setAutoAccept(boolean autoAccept) {
        this.autoAccept = autoAccept;
    }

    public boolean isAutoAccept() {
        return autoAccept;
    }

    /**
     * One consumer step: receives a delivery and hands it to the listener.
     *
     * @return the delivery, or null when none was there
     */
    public Delivery poll(Receiver receiver) throws Exception {
        Delivery d = receiver.receive(1, TimeUnit.MILLISECONDS);
        last = d;
        if (d != null) {
            doInvokeListener(d, () -> { });
        }
        return d;
    }

    /** The delivery of the last {@link #poll} (test access). */
    public Delivery lastDelivery() {
        return last;
    }

    private void doInvokeListener(Delivery delivery, Runnable credit) throws Exception {
        AtomicBoolean acked = new AtomicBoolean();
        AmqpAcknowledgment ack = null;
        if (!autoAccept) {
            ack = status -> {
                try {
                    switch (status) {
                        case ACCEPT:
                            delivery.accept();
                            break;
                        case REJECT:
                            delivery.disposition(DeliveryState.rejected(null, null), true);
                            break;
                        default:
                            delivery.release();
                    }
                    acked.set(true);
                    credit.run();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            };
        }
        try {
            MessageListener l = proxy;
            if (l instanceof ProtonDeliveryListener) {
                if (l instanceof AcknowledgingProtonDeliveryListener) {
                    ((AcknowledgingProtonDeliveryListener) l).onDelivery(delivery, ack);
                } else {
                    ((ProtonDeliveryListener) l).onDelivery(delivery);
                }
            } else {
                Message m = ProtonUtils.fromProtonMessage(delivery.message());
                if (ack != null) {
                    m.setAmqpAcknowledgment(ack);
                }
                proxy.onMessage(m);
            }
        } catch (Exception e) {
            if (autoAccept) {
                credit.run();
            } else if (!acked.get()) {
                delivery.release();
                credit.run();
            }
            throw e;
        }
        if (autoAccept) {
            credit.run();
        }
    }
}
