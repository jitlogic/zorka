package com.jitlogic.zorka.instrument.jms;

import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.jms.fake.FakeMessage;
import com.jitlogic.zorka.instrument.jms.fake.FakeMessageProducer;
import com.jitlogic.zorka.instrument.jms.fake.FakeProducer;
import com.jitlogic.zorka.instrument.messaging.MessagingDestinations;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.util.Arrays;
import java.util.Collection;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The send Probes in each namespace: one Span and one count per message, context written, links, labels. */
@RunWith(Parameterized.class)
public class JmsSendUnitTest {

    private static final String TRACEPARENT = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";

    @Parameterized.Parameters(name = "{0}")
    public static Collection<Object[]> namespaces() {
        return Arrays.asList(new Object[][]{{"javax"}, {"jakarta"}});
    }

    private final String ns;
    private JmsFixture f;

    public JmsSendUnitTest(String ns) {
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

    private Object sendTo(Object dest, FakeMessage msg) {
        return f.call("SEND_TO", new Object[]{new FakeMessageProducer(null), dest, msg}, null);
    }

    @Test
    public void nestedSendOverloadsGiveOneSpanAndOneCount() {
        start();
        Object orders = f.queue("orders");
        FakeMessageProducer producer = new FakeMessageProducer(orders);
        FakeMessage msg = new FakeMessage();

        // send(Message) -> send(Destination, Message) -> send(Destination, Message, int, int, long)
        f.call("SEND", new Object[]{producer, msg}, () ->
            f.call("SEND_TO", new Object[]{producer, orders, msg}, () ->
                f.call("SEND_TO", new Object[]{producer, orders, msg}, null)));

        TraceRecord send = f.only("send");
        Map<String, Object> a = f.attrs(send);
        assertEquals(TraceTypes.MESSAGING, f.type(send));
        assertEquals("jms", a.get("messaging.system"));
        assertEquals("send", a.get("messaging.operation.name"));
        assertEquals("orders", a.get("messaging.destination.name"));
        assertFalse(a.toString(), a.containsKey("messaging.destination.temporary"));
        assertEquals(1L, f.zabbix("messaging.sent.count[jms,send,orders]"));
        assertEquals(1L, f.zabbix("messaging.client.calls[jms,send,orders]"));
    }

    @Test
    public void jmsProducerSendDelegatingToMessageProducerGivesOneSpanAndOneCount() {
        start();
        Object orders = f.queue("orders");
        FakeProducer producer = new FakeProducer().setProperty("tenant", "t1");
        FakeMessage msg = new FakeMessage();

        f.call("PRODUCER_SEND", new Object[]{producer, orders, msg}, () -> {
            producer.copyTo(msg);
            return f.call("SEND_TO", new Object[]{new FakeMessageProducer(null), orders, msg}, null);
        });

        assertEquals(f.describe(), 1, f.spans("send").size());
        assertEquals(1L, f.zabbix("messaging.sent.count[jms,send,orders]"));
        assertEquals("t1", msg.properties().get("tenant"));
        assertTrue(msg.properties().toString(), msg.properties().containsKey("traceparent"));
    }

    @Test
    public void rootSendWritesItsOwnContextIntoTheMessage() {
        start();
        FakeMessage msg = new FakeMessage();

        sendTo(f.queue("orders"), msg);

        TraceRecord send = f.only("send");
        DTraceContext ctx = JmsFixture.ctx(send);
        assertEquals(0L, ctx.getParentId());
        assertEquals("00-" + ctx.getTraceIdHex() + "-" + ctx.getSpanIdHex() + "-01", msg.properties().get("traceparent"));
        assertEquals("PRODUCER", f.attrs(send).get("span.kind"));
    }

    @Test
    public void b3AndUberHeadersAreWrittenWithEncodedNames() {
        for (String propagation : new String[]{"zipkin", "jaeger"}) {
            start("tracer.propagation", propagation);
            FakeMessage msg = new FakeMessage().rejectDashes();

            sendTo(f.queue("orders"), msg);

            assertFalse(propagation + ": " + msg.properties(), msg.properties().isEmpty());
            for (String name : msg.properties().keySet()) {
                assertFalse(propagation + ": " + name, name.contains("-"));
            }
            String expected = "zipkin".equals(propagation) ? "x__dash__b3__dash__traceid" : "uber__dash__trace__dash__id";
            assertTrue(propagation + ": " + msg.properties(), msg.properties().containsKey(expected));
            assertEquals(1, f.spans("send").size());
        }
    }

    @Test
    public void anExistingTraceparentOnTheMessageIsKeptAndLinked() {
        start();
        FakeMessage msg = new FakeMessage().property("traceparent", TRACEPARENT);

        sendTo(f.queue("orders"), msg);

        assertEquals(1, msg.properties().size());
        assertEquals(TRACEPARENT, msg.properties().get("traceparent"));
        assertEquals("0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331", f.attrs(f.only("send")).get("zorka.links"));
    }

    @Test
    public void anExistingTraceparentOnTheJmsProducerIsKeptAndLinked() {
        start();
        Object orders = f.queue("orders");
        FakeProducer producer = new FakeProducer().setProperty("traceparent", TRACEPARENT);
        FakeMessage msg = new FakeMessage();

        f.call("PRODUCER_SEND", new Object[]{producer, orders, msg}, () -> {
            producer.copyTo(msg);
            return null;
        });

        assertEquals(TRACEPARENT, msg.properties().get("traceparent"));
        assertEquals(1, msg.properties().size());
        assertEquals("0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331", f.attrs(f.only("send")).get("zorka.links"));
    }

    @Test
    public void aMessageThatCannotBeWrittenIsSentUnchangedWithoutAgentError() {
        for (FakeMessage msg : new FakeMessage[]{new FakeMessage().readOnly(), new FakeMessage().rejectDashes()}) {
            start("tracer.propagation", "zipkin");
            long errors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);
            Object ret = sendTo(f.queue("orders"), msg);

            assertNull(ret);
            assertEquals(errors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
            assertEquals(f.describe(), 1, f.spans("send").size());
            assertEquals(1L, f.zabbix("messaging.sent.count[jms,send,orders]"));
        }
        FakeMessage ro = new FakeMessage().readOnly();
        start();
        sendTo(f.queue("orders"), ro);
        assertTrue(ro.properties().isEmpty());
    }

    @Test
    public void messageIdIsReadOnReturn() {
        start();
        FakeMessage msg = new FakeMessage().id(null);

        f.call("SEND_TO", new Object[]{new FakeMessageProducer(null), f.queue("orders"), msg}, () -> {
            msg.setJMSMessageID("ID:sent-1");
            return null;
        });

        assertEquals("ID:sent-1", f.attrs(f.only("send")).get("messaging.message.id"));
    }

    @Test
    public void temporaryDestinationKeepsItsNameOnTheSpanAndIsLabelledTemporary() {
        start();

        sendTo(f.temporaryQueue("ID:tmp-1"), new FakeMessage());
        sendTo(f.temporaryTopic("ID:tmp-2"), new FakeMessage());

        for (TraceRecord r : f.spans("send")) {
            assertEquals(Boolean.TRUE, f.attrs(r).get("messaging.destination.temporary"));
        }
        assertEquals("ID:tmp-1", f.attrs(f.spans("send").get(0)).get("messaging.destination.name"));
        assertEquals(2L, f.zabbix("messaging.sent.count[jms,send," + MessagingDestinations.TEMPORARY + "]"));
        assertEquals(0L, f.zabbix("messaging.sent.count[jms,send,ID:tmp-1]"));
    }

    @Test
    public void aFailedSendIsAnErrorSpanAndStillCountsAsSent() {
        start();
        try {
            f.call("SEND_TO", new Object[]{new FakeMessageProducer(null), f.queue("orders"), new FakeMessage()},
                () -> {
                    throw new IllegalStateException("broker down");
                });
            fail("no exception");
        } catch (IllegalStateException e) {
            assertEquals("broker down", e.getMessage());
        }

        TraceRecord send = f.only("send");
        assertTrue(JmsFixture.isError(send));
        assertEquals(IllegalStateException.class.getName(), f.attrs(send).get("error.type"));
        assertEquals(1L, f.zabbix("messaging.sent.count[jms,send,orders]"));
        assertEquals(1L, f.zabbix("messaging.client.errors[jms,send,orders]"));
    }

    @Test
    public void sendInsideATraceIsAChildSpan() {
        start();
        FakeMessage trigger = new FakeMessage().destination(f.queue("trigger"));
        FakeMessage msg = new FakeMessage();

        f.call("LISTENER", new Object[]{null, trigger}, () -> sendTo(f.queue("orders"), msg));

        TraceRecord process = f.only("process");
        TraceRecord send = f.only("send");
        assertEquals(JmsFixture.ctx(process).getSpanId(), JmsFixture.ctx(send).getParentId());
        assertEquals(JmsFixture.ctx(process).getTraceIdHex(), JmsFixture.ctx(send).getTraceIdHex());
    }

    /** A producer whose destination cannot be read. */
    public static class HostileProducer {
        public Object getDestination() {
            throw new IllegalStateException("closed");
        }
    }

    @Test
    public void sendUsesTheProducersDestination() {
        start();

        f.call("SEND", new Object[]{new FakeMessageProducer(f.queue("bound")), new FakeMessage()}, null);

        assertEquals("bound", f.attrs(f.only("send")).get("messaging.destination.name"));
        assertEquals(1L, f.zabbix("messaging.sent.count[jms,send,bound]"));
    }

    @Test
    public void sendOfAProducerWithoutReadableDestinationHasNone() {
        for (Object producer : new Object[]{new HostileProducer(), new Object(), new FakeMessageProducer(null)}) {
            start();

            f.call("SEND", new Object[]{producer, new FakeMessage()}, null);

            Map<String, Object> a = f.attrs(f.only("send"));
            assertEquals("send", a.get("messaging.operation.name"));
            assertFalse(a.toString(), a.containsKey("messaging.destination.name"));
            assertEquals(1L, f.zabbix("messaging.sent.count[]"));
        }
    }
}
