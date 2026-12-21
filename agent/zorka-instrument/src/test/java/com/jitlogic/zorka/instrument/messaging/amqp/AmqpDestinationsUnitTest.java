package com.jitlogic.zorka.instrument.messaging.amqp;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Destination names and flags of the {@code messaging/amqp} Spans and metric labels (AC 5). */
public class AmqpDestinationsUnitTest {

    @Test
    public void aRabbitQueueAddressNamesTheQueue() {
        assertEquals("orders", AmqpDestinations.name("/queues/orders"));
    }

    @Test
    public void aRabbitExchangeAddressNamesTheExchangeWithoutTheRoutingKey() {
        assertEquals("ex", AmqpDestinations.name("/exchanges/ex/rk"));
        assertEquals("ex", AmqpDestinations.name("/exchanges/ex"));
    }

    @Test
    public void addressPartsArePercentDecoded() {
        assertEquals("a/b", AmqpDestinations.name("/queues/a%2Fb"));
        assertEquals("zażółć", AmqpDestinations.name("/queues/za%C5%BC%C3%B3%C5%82%C4%87"));
    }

    @Test
    public void otherAddressesAreKeptAsGiven() {
        assertEquals("topic://x", AmqpDestinations.name("topic://x"));
        assertEquals("orders", AmqpDestinations.name("orders"));
        assertEquals("/queues/bad%zz", AmqpDestinations.name("/queues/bad%zz"));
        assertNull(AmqpDestinations.name(null));
    }

    @Test
    public void aDynamicLinkIsTemporaryAndLabelledTemporary() {
        AmqpDestinations.Destination d = AmqpDestinations.of(null, "/queues/server-named", false, true);
        assertEquals("server-named", d.name());
        assertTrue(d.temporary());
        assertFalse(d.anonymous());
        assertEquals("(temporary)", d.label());
    }

    @Test
    public void aDirectReplyToAddressOnANonDynamicAnonymousSenderIsTemporaryAndAnonymous() {
        AmqpDestinations.Destination d = AmqpDestinations.of("/queues/amq.rabbitmq.reply-to.abc%3D", null, true,
            false);
        assertEquals("amq.rabbitmq.reply-to.abc=", d.name());
        assertTrue(d.temporary());
        assertTrue(d.anonymous());
        assertEquals("(temporary)", d.label());
    }

    @Test
    public void aServerNamedQueueIsAnonymousAndLabelledTemporary() {
        AmqpDestinations.Destination d = AmqpDestinations.of(null, "amq.gen-1", false, false);
        assertEquals("amq.gen-1", d.name());
        assertFalse(d.temporary());
        assertTrue(d.anonymous());
        assertEquals("(temporary)", d.label());
    }

    @Test
    public void anAnonymousSenderTakesTheDestinationFromTheMessage() {
        AmqpDestinations.Destination d = AmqpDestinations.of("/queues/q", null, true, false);
        assertEquals("q", d.name());
        assertTrue(d.anonymous());
        assertFalse(d.temporary());
        assertEquals("q", d.label());
    }

    @Test
    public void theMessageAddressWinsOverTheLinkAddressAndAPlainQueueKeepsItsName() {
        AmqpDestinations.Destination d = AmqpDestinations.of("/queues/a", "/queues/b", false, false);
        assertEquals("a", d.name());
        assertEquals("a", d.label());
        assertEquals("b", AmqpDestinations.of(null, "/queues/b", false, false).label());
    }
}
