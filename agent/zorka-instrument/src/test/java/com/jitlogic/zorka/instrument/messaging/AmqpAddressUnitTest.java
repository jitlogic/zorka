package com.jitlogic.zorka.instrument.messaging;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** RabbitMQ 4 address v2 parsing shared by the AMQP 1.0 Probes of {@code messaging/amqp} and {@code messaging/rabbit}. */
public class AmqpAddressUnitTest {

    @Test
    public void queueAddressesNameTheQueue() {
        AmqpAddress a = AmqpAddress.parse("/queues/orders");
        assertEquals("orders", a.name());
        assertTrue(a.queue());
        assertNull(a.routingKey());
    }

    @Test
    public void exchangeAddressesNameTheExchangeAndKeepTheRoutingKey() {
        AmqpAddress a = AmqpAddress.parse("/exchanges/ex/rk");
        assertEquals("ex", a.name());
        assertFalse(a.queue());
        assertEquals("rk", a.routingKey());
        assertNull(AmqpAddress.parse("/exchanges/ex").routingKey());
        assertEquals("a/b", AmqpAddress.parse("/exchanges/e%2Fx/a%2Fb").routingKey());
        assertEquals("e/x", AmqpAddress.parse("/exchanges/e%2Fx/a%2Fb").name());
    }

    @Test
    public void malformedOrForeignAddressesAreKeptAsGiven() {
        assertEquals("/queues/bad%zz", AmqpAddress.parse("/queues/bad%zz").name());
        assertEquals("/queues/", AmqpAddress.parse("/queues/").name());
        assertEquals("bad%zz", AmqpAddress.parse("/exchanges/ex/bad%zz").routingKey());
        assertEquals("topic://x", AmqpAddress.parse("topic://x").name());
        assertFalse(AmqpAddress.parse("topic://x").queue());
        assertNull(AmqpAddress.parse(null).name());
    }

    @Test
    public void decodingIsUtf8AndLeavesPlusAlone() {
        assertEquals("zażółć", AmqpAddress.decode("za%C5%BC%C3%B3%C5%82%C4%87"));
        assertEquals("a+b", AmqpAddress.decode("a+b"));
        assertNull(AmqpAddress.decode("%C5"));
        assertNull(AmqpAddress.decode("%2"));
    }
}
