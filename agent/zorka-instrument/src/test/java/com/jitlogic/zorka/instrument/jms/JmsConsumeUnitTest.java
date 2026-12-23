package com.jitlogic.zorka.instrument.jms;

import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.jms.fake.FakeMapMessage;
import com.jitlogic.zorka.instrument.jms.fake.FakeMessage;
import com.jitlogic.zorka.instrument.jms.fake.FakeMessageProducer;
import com.jitlogic.zorka.instrument.jms.fake.FakeQueueReceiver;
import com.jitlogic.zorka.instrument.messaging.MessagingDestinations;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collection;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The listener and receive Probes in each namespace (and Spring's listener): Spans, parents, links, attributes. */
@RunWith(Parameterized.class)
public class JmsConsumeUnitTest {

    private static final String TRACE_ID = "0af7651916cd43dd8448eb211c80319c";
    private static final String SPAN_ID = "b7ad6b7169203331";
    private static final String TRACEPARENT = "00-" + TRACE_ID + "-" + SPAN_ID + "-01";

    @Parameterized.Parameters(name = "{0}")
    public static Collection<Object[]> namespaces() {
        return Arrays.asList(new Object[][]{{"javax"}, {"jakarta"}});
    }

    private final String ns;
    private JmsFixture f;

    public JmsConsumeUnitTest(String ns) {
        this.ns = ns;
    }

    private JmsFixture start(String... props) {
        if (f != null) {
            f.close();
        }
        f = new JmsFixture(ns, props);
        return f;
    }

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
        }
    }

    private Object listener(FakeMessage msg) {
        return f.call("LISTENER", new Object[]{null, msg}, null);
    }

    private Object receive(Object result) {
        return f.call("RECEIVE", new Object[]{null}, () -> result);
    }

    @Test
    public void adapterOnMessageCallingSessionAwareOnMessageGivesOneSpanAndOneCount() {
        start();
        FakeMessage msg = new FakeMessage().destination(f.queue("orders"));

        f.call("LISTENER", new Object[]{null, msg}, () ->
            f.call("SPRING_JMS_SESSION_LISTENER", new Object[]{null, msg, null}, null));

        TraceRecord process = f.only("process");
        Map<String, Object> a = f.attrs(process);
        assertEquals(TraceTypes.MESSAGING, f.type(process));
        assertEquals("jms", a.get("messaging.system"));
        assertEquals("process", a.get("messaging.operation.name"));
        assertEquals("orders", a.get("messaging.destination.name"));
        assertEquals("CONSUMER", a.get("span.kind"));
        assertEquals(1L, f.zabbix("messaging.process.calls[jms,process,orders]"));
        assertEquals(1L, f.zabbix("messaging.consumed.count[jms,process,orders]"));
    }

    @Test
    public void springSessionAwareListenerAloneGivesTheSpan() {
        start();
        FakeMessage msg = new FakeMessage().destination(f.queue("orders"));

        f.call("SPRING_JMS_SESSION_LISTENER", new Object[]{null, msg, null}, null);

        assertEquals("orders", f.attrs(f.only("process")).get("messaging.destination.name"));
        assertEquals(1L, f.zabbix("messaging.consumed.count[jms,process,orders]"));
    }

    @Test
    public void listenerOfASentMessageIsParentedToTheSendSpan() {
        for (String propagation : new String[]{"w3c", "zipkin", "jaeger"}) {
            start("tracer.propagation", propagation);
            Object orders = f.queue("orders");
            FakeMessage msg = new FakeMessage().destination(orders);

            f.call("SEND_TO", new Object[]{new FakeMessageProducer(null), orders, msg}, null);
            listener(msg);

            TraceRecord send = f.only("send");
            TraceRecord process = f.only("process");
            assertEquals(propagation, JmsFixture.ctx(send).getTraceIdHex(), JmsFixture.ctx(process).getTraceIdHex());
            assertEquals(propagation, JmsFixture.ctx(send).getSpanId(), JmsFixture.ctx(process).getParentId());
        }
    }

    @Test
    public void listenerReadsEncodedAndRawB3Names() {
        String[][] variants = {
            {"x__dash__b3__dash__traceid", "x__dash__b3__dash__spanid", "x__dash__b3__dash__sampled"},
            {"x-b3-traceid", "x-b3-spanid", "x-b3-sampled"}};
        for (String[] names : variants) {
            start("tracer.propagation", "zipkin");
            FakeMessage msg = new FakeMessage().property(names[0], TRACE_ID).property(names[1], SPAN_ID)
                .property(names[2], "1");

            listener(msg);

            DTraceContext ctx = JmsFixture.ctx(f.only("process"));
            assertEquals(names[0], TRACE_ID, ctx.getTraceIdHex());
            assertEquals(names[0], SPAN_ID, ctx.getParentIdHex());
        }
    }

    @Test
    public void receiveOutsideATraceGivesNoSpanAndNoCount() {
        start();

        receive(new FakeMessage().destination(f.queue("orders")));

        assertTrue(f.describe(), f.spans().isEmpty());
        assertEquals(0L, f.zabbix("messaging.client.calls[jms,receive,orders]"));
        assertEquals(0L, f.zabbix("messaging.consumed.count[jms,receive,orders]"));
    }

    @Test
    public void receiveInsideATraceIsAChildSpanLinkedToTheMessageContext() {
        start();
        FakeMessage trigger = new FakeMessage().destination(f.queue("trigger"));
        FakeMessage reply = new FakeMessage().destination(f.temporaryQueue("ID:reply-1"))
            .property("traceparent", TRACEPARENT);

        f.call("LISTENER", new Object[]{null, trigger}, () -> receive(reply));

        TraceRecord process = f.only("process");
        TraceRecord rcv = f.only("receive");
        Map<String, Object> a = f.attrs(rcv);
        assertEquals(JmsFixture.ctx(process).getSpanId(), JmsFixture.ctx(rcv).getParentId());
        assertEquals(JmsFixture.ctx(process).getTraceIdHex(), JmsFixture.ctx(rcv).getTraceIdHex());
        assertEquals(TRACE_ID + "-" + SPAN_ID, a.get("zorka.links"));
        assertEquals("CLIENT", a.get("span.kind"));
        assertEquals("ID:reply-1", a.get("messaging.destination.name"));
        assertEquals(Boolean.TRUE, a.get("messaging.destination.temporary"));
        String temp = MessagingDestinations.TEMPORARY;
        assertEquals(1L, f.zabbix("messaging.client.calls[jms,receive," + temp + "]"));
        assertEquals(1L, f.zabbix("messaging.consumed.count[jms,receive," + temp + "]"));
        assertEquals(1L, f.zabbix("messaging.consumed.count[jms,process,trigger]"));
    }

    @Test
    public void receiveTakesTheConsumersTemporaryQueueWhenTheMessageNamesAPlainOne() {
        // Artemis rebuilds a received reply's JMSDestination from its address as a plain queue; the consumer keeps
        // the temporary queue it was created on
        start();
        FakeMessage trigger = new FakeMessage().destination(f.queue("trigger"));
        FakeMessage reply = new FakeMessage().destination(f.queue("reply-2"));
        FakeQueueReceiver consumer = new FakeQueueReceiver(f.temporaryQueue("reply-2"));

        f.call("LISTENER", new Object[]{null, trigger}, () -> f.call("RECEIVE", new Object[]{consumer}, () -> reply));

        Map<String, Object> a = f.attrs(f.only("receive"));
        assertEquals("reply-2", a.get("messaging.destination.name"));
        assertEquals(Boolean.TRUE, a.get("messaging.destination.temporary"));
        String temp = MessagingDestinations.TEMPORARY;
        assertEquals(1L, f.zabbix("messaging.consumed.count[jms,receive," + temp + "]"));
        assertEquals(0L, f.zabbix("messaging.consumed.count[jms,receive,reply-2]"));
    }

    @Test
    public void receiveKeepsTheMessagesDestinationWhenTheConsumersIsNotTemporary() {
        start();
        FakeMessage trigger = new FakeMessage().destination(f.queue("trigger"));
        FakeMessage msg = new FakeMessage().destination(f.queue("orders"));
        FakeQueueReceiver consumer = new FakeQueueReceiver(f.queue("other"));

        f.call("LISTENER", new Object[]{null, trigger}, () -> f.call("RECEIVE", new Object[]{consumer}, () -> msg));

        Map<String, Object> a = f.attrs(f.only("receive"));
        assertEquals("orders", a.get("messaging.destination.name"));
        assertEquals(1L, f.zabbix("messaging.consumed.count[jms,receive,orders]"));
    }

    @Test
    public void receiveReturningNullGivesNoSpanAndNoCount() {
        start();
        FakeMessage trigger = new FakeMessage().destination(f.queue("trigger"));

        f.call("LISTENER", new Object[]{null, trigger}, () -> receive(null));

        assertEquals(f.describe(), 1, f.spans().size());
        assertEquals(0, f.spans("receive").size());
        assertEquals(1, f.spans("process").size());
        assertEquals(0L, f.zabbix("messaging.client.calls[jms,receive]"));
        assertEquals(0L, f.zabbix("messaging.consumed.count[jms,receive]"));
    }

    @Test
    public void failedReceiveInsideATraceIsAnErrorWithoutConsumedCount() {
        start();
        FakeMessage trigger = new FakeMessage().destination(f.queue("trigger"));

        f.call("LISTENER", new Object[]{null, trigger}, () -> {
            try {
                f.call("RECEIVE", new Object[]{null}, () -> {
                    throw new IllegalStateException("closed");
                });
                fail("no exception");
            } catch (IllegalStateException e) {
                // expected
            }
            return null;
        });

        assertTrue(JmsFixture.isError(f.only("receive")));
        assertEquals(1L, f.zabbix("messaging.client.errors[jms,receive]"));
        assertEquals(0L, f.zabbix("messaging.consumed.count[jms,receive]"));
    }

    @Test
    public void redeliveryAttributesWithoutFetchAttrs() {
        start("jms.fetch.attrs", "no");
        FakeMessage msg = new FakeMessage().redelivered(true).objectProperty("JMSXDeliveryCount", 2)
            .destination(f.queue("flaky"));

        listener(msg);

        Map<String, Object> a = f.attrs(f.only("process"));
        assertEquals(Boolean.TRUE, a.get("messaging.jms.message.redelivered"));
        assertEquals("2", String.valueOf(a.get("messaging.jms.message.delivery_count")));
        assertFalse(a.toString(), a.containsKey("messaging.jms.message.priority"));
        assertFalse(a.toString(), a.containsKey("messaging.message.id"));
    }

    @Test
    public void firstDeliveryHasRedeliveredFalseAndNoCountWithoutTheProperty() {
        start();

        listener(new FakeMessage());

        Map<String, Object> a = f.attrs(f.only("process"));
        assertEquals(Boolean.FALSE, a.get("messaging.jms.message.redelivered"));
        assertFalse(a.toString(), a.containsKey("messaging.jms.message.delivery_count"));
    }

    @Test
    public void failedListenerIsAnErrorAndCountsConsumed() {
        start();
        FakeMessage msg = new FakeMessage().destination(f.queue("flaky"));
        try {
            f.call("LISTENER", new Object[]{null, msg}, () -> {
                throw new IllegalStateException("boom");
            });
            fail("no exception");
        } catch (IllegalStateException e) {
            // expected
        }

        TraceRecord process = f.only("process");
        assertTrue(JmsFixture.isError(process));
        assertEquals(IllegalStateException.class.getName(), f.attrs(process).get("error.type"));
        assertEquals(1L, f.zabbix("messaging.process.calls[jms,process,flaky]"));
        assertEquals(1L, f.zabbix("messaging.process.errors[jms,process,flaky]"));
        assertEquals(1L, f.zabbix("messaging.consumed.count[jms,process,flaky]"));
    }

    @Test
    public void fetchAllCopiesHeadersTextAndPropertiesButNoTraceProperties() {
        start("jms.fetch.all", "yes");
        FakeMessage msg = new FakeMessage().text("hello").property("tenant", "t1").property("traceparent", TRACEPARENT)
            .property("x__dash__b3__dash__traceid", TRACE_ID).property("x-b3-spanid", SPAN_ID)
            .property("uberctx__dash__user", "u").property("uberctx-user2", "u2");

        listener(msg);

        Map<String, Object> a = f.attrs(f.only("process"));
        assertEquals("ID:42", a.get("messaging.message.id"));
        assertEquals("corr-1", a.get("messaging.message.conversation_id"));
        assertEquals("7", String.valueOf(a.get("messaging.jms.message.priority")));
        assertEquals("order", a.get("messaging.jms.message.type"));
        assertTrue(a.toString(), a.containsKey("messaging.jms.message.timestamp"));
        assertTrue(a.toString(), a.containsKey("messaging.jms.message.delivery_mode"));
        assertTrue(a.toString(), a.containsKey("messaging.jms.message.expiration"));
        assertEquals("hello", a.get("messaging.message.body"));
        assertEquals("t1", a.get("messaging.jms.message.property.tenant"));
        for (String k : a.keySet()) {
            assertFalse(k, k.startsWith("messaging.jms.message.property.")
                && !k.equals("messaging.jms.message.property.tenant"));
        }
    }

    @Test
    public void fetchMapCopiesMapEntriesWithBytesAsHex() {
        start("jms.fetch.map", "yes", "jms.fetch.attrs", "no");
        FakeMapMessage msg = new FakeMapMessage().put("body", "Hello".getBytes(StandardCharsets.US_ASCII))
            .put("s", "abc").put("n", 42);

        listener(msg);

        Map<String, Object> a = f.attrs(f.only("process"));
        assertEquals(a.toString(), "48656c6c6f", a.get("messaging.jms.message.map.body"));
        assertEquals("abc", a.get("messaging.jms.message.map.s"));
        assertEquals("42", a.get("messaging.jms.message.map.n"));
    }

    @Test
    public void fetchOptionsApplyToSendAndReceiveSpansToo() {
        start("jms.fetch.text", "yes");
        FakeMessage trigger = new FakeMessage();

        f.call("LISTENER", new Object[]{null, trigger}, () -> {
            f.call("SEND_TO", new Object[]{new FakeMessageProducer(null), f.queue("q"),
                new FakeMessage().text("out")}, null);
            return receive(new FakeMessage().text("in"));
        });

        assertEquals("out", f.attrs(f.only("send")).get("messaging.message.body"));
        assertEquals("in", f.attrs(f.only("receive")).get("messaging.message.body"));
        assertNull(f.attrs(f.only("send")).get("messaging.jms.message.redelivered"));
    }

    /** A topic subscriber: no {@code getQueue()}. */
    public static class TopicSubscriber {
        private final Object topic;

        TopicSubscriber(Object topic) {
            this.topic = topic;
        }

        public Object getTopic() {
            return topic;
        }
    }

    /** A consumer whose destinations cannot be read. */
    public static class HostileConsumer {
        public Object getQueue() {
            throw new IllegalStateException("closed");
        }

        public Object getTopic() {
            throw new IllegalStateException("closed");
        }
    }

    @Test
    public void receiveTakesTheConsumersTemporaryTopic() {
        start();
        FakeMessage trigger = new FakeMessage().destination(f.queue("trigger"));
        FakeMessage msg = new FakeMessage().destination(f.queue("reply-3"));
        Object consumer = new TopicSubscriber(f.temporaryTopic("reply-3"));

        f.call("LISTENER", new Object[]{null, trigger}, () -> f.call("RECEIVE", new Object[]{consumer}, () -> msg));

        Map<String, Object> a = f.attrs(f.only("receive"));
        assertEquals("reply-3", a.get("messaging.destination.name"));
        assertEquals(Boolean.TRUE, a.get("messaging.destination.temporary"));
    }

    @Test
    public void receiveKeepsTheMessagesDestinationWhenTheConsumersCannotBeRead() {
        for (Object consumer : new Object[]{new HostileConsumer(), new Object()}) {
            start();
            FakeMessage trigger = new FakeMessage().destination(f.queue("trigger"));
            FakeMessage msg = new FakeMessage().destination(f.queue("orders"));

            f.call("LISTENER", new Object[]{null, trigger}, () -> f.call("RECEIVE", new Object[]{consumer}, () -> msg));

            assertEquals("orders", f.attrs(f.only("receive")).get("messaging.destination.name"));
        }
    }
}
