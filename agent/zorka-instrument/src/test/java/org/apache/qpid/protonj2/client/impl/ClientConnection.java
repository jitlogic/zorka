package org.apache.qpid.protonj2.client.impl;

import org.apache.qpid.protonj2.client.Connection;
import org.apache.qpid.protonj2.client.Receiver;
import org.apache.qpid.protonj2.client.Sender;
import org.apache.qpid.protonj2.client.transport.Transport;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Fake of {@code ClientConnection}, with a broker of its own: every address is a queue; a sent message is put into
 * the queue of its {@code to} address (else the sender's) and received by a receiver on that address.
 */
public class ClientConnection implements Connection {

    private static final AtomicInteger DYNAMIC = new AtomicInteger();

    private final Transport transport;
    private final Map<String, Deque<ClientDelivery.Wire>> queues = new HashMap<String, Deque<ClientDelivery.Wire>>();

    public ClientConnection(final String host, final int port) {
        this.transport = new Transport() {
            @Override
            public String getHost() {
                return host;
            }

            @Override
            public int getPort() {
                return port;
            }
        };
    }

    synchronized void enqueue(String address, ClientDelivery.Wire wire) {
        Deque<ClientDelivery.Wire> q = queues.get(address);
        if (q == null) {
            q = new ArrayDeque<ClientDelivery.Wire>();
            queues.put(address, q);
        }
        q.add(wire);
    }

    synchronized ClientDelivery.Wire dequeue(String address) {
        Deque<ClientDelivery.Wire> q = queues.get(address);
        return q != null ? q.poll() : null;
    }

    @Override
    public ClientSender openSender(String address) {
        return new ClientSender(this, address, false);
    }

    @Override
    public ClientSender openAnonymousSender() {
        return new ClientSender(this, null, false);
    }

    /** A sender opened on a dynamic (server-named) target. */
    public ClientSender openDynamicSender() {
        return new ClientSender(this, "/queues/amq.dyn-" + DYNAMIC.incrementAndGet(), true);
    }

    @Override
    public ClientReceiver openReceiver(String address) {
        return new ClientReceiver(this, address, false);
    }

    /** As RabbitMQ 4 names a dynamic receiver: a direct reply-to address, percent-encoded. */
    @Override
    public ClientReceiver openDynamicReceiver() {
        return new ClientReceiver(this, "/queues/amq.rabbitmq.reply-to.tok" + DYNAMIC.incrementAndGet() + "%3D",
            true);
    }

    @Override
    public void close() {
    }
}
