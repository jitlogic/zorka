package com.jitlogic.zorka.instrument.spring.cloud;

import org.junit.Test;
import org.springframework.messaging.MessageChannel;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static java.util.Arrays.asList;
import static java.util.Collections.emptyList;
import static java.util.Collections.nCopies;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** {@code stream.binding.name}: which Span gets it, and when nothing does. */
public class StreamProbesUnitTest extends StreamTestBase {

    private static final String[] PRODUCER_PROBES =
        {"STREAM_BIND_PRODUCER", "STREAM_SENDING_HANDLER", "STREAM_PRODUCE"};

    /** A Module the agent is started without; set before {@link #start}. */
    private String leftOut;

    @Override
    protected String[] modules() {
        List<String> ret = new ArrayList<String>(Arrays.asList(super.modules()));
        ret.remove(leftOut);
        return ret.toArray(new String[0]);
    }

    private boolean registered(String probe) {
        return f.sdefs().containsKey(probe);
    }

    // ---- consumer side ----

    @Test
    public void aBoundInputChannelNamesTheSpanAroundItsMessages() {
        start();
        Object in = bindConsumer(channel(), named("in-0"), m -> handle("record", NOTHING));

        outer(() -> deliver(in));

        assertEquals(asList("in-0"), bindingNames("http"));
        assertEquals("only the handler is a Span", asList((Object) null), bindingNames("integration"));
    }

    @Test
    public void eachBindingGivesItsOwnName() {
        start();
        Object first = bindConsumer(channel(), named("first-0"), sink());
        Object second = bindConsumer(channel(), named("second-0"), sink());

        outer(() -> deliver(second));
        outer(() -> deliver(first));

        assertEquals(asList("second-0", "first-0"), bindingNames("http"));
    }

    @Test
    public void unregisteredChannelsAndEmptyNamesSetNothing() {
        start();
        bindConsumer(channel(), named("in-0"), sink());
        MessageChannel other = channel();
        Object unbound = endpoint(() -> other, sink());
        Object empty = bindConsumer(channel(), named(""), sink());
        Object unnamed = bindConsumer(channel(), named(null), sink());

        outer(() -> {
            deliver(unbound);
            deliver(empty);
            deliver(unnamed);
        });

        assertEquals(asList((Object) null), bindingNames("http"));
    }

    @Test
    public void outsideATraceNothingIsSet() {
        start("integration.instrument", "no");
        Object in = bindConsumer(channel(), named("in-0"), sink());

        deliver(in);
        assertEquals(emptyList(), bindingNames("http"));
        assertEquals(emptyList(), bindingNames("integration"));

        outer(() -> deliver(in));
        assertEquals(asList("in-0"), bindingNames("http"));
    }

    @Test
    public void theInboundProbeOfSpringIntegrationWorksOnTheSameMethod() {
        start();
        Object in = bindConsumer(channel(), named("in-0"), sink());

        deliver(in);
        outer(() -> deliver(in));

        assertEquals("the Root Span of the message outside a trace", 1, spans().size());
        assertEquals(asList("in-0"), bindingNames("http"));
    }

    // ---- producer side ----

    @Test
    public void aProducerBindingNamesTheSpanOfItsHandler() {
        start();
        Object out = bindProducer(named("out-0"), publishing(m -> handle("delegate", NOTHING)));

        outer(() -> send(out));

        assertEquals("the delegate's Span, then the binding's", asList(null, "out-0"), bindingNames("integration"));
        assertEquals(asList((Object) null), bindingNames("http"));
    }

    @Test
    public void emptyNamesAndHandlersOfNoBindingSetNothing() {
        start();
        bindProducer(named("out-0"), publishing(sink()));
        Object empty = bindProducer(named(""), publishing(sink()));
        Object unnamed = bindProducer(named(null), publishing(sink()));
        Object unbound = handlerOutsideABinding();

        outer(() -> {
            send(empty);
            send(unnamed);
            send(unbound);
        });

        assertEquals(nCopies(3, null), bindingNames("integration"));
        assertEquals(asList((Object) null), bindingNames("http"));
    }

    @Test
    public void aBindingThatFailsLeavesNoNameBehind() {
        start();
        RuntimeException e = new IllegalStateException();
        assertThrows(e, () -> bindProducer(named("out-0"), failing(e)));

        send(handlerOutsideABinding());

        assertEquals(asList((Object) null), bindingNames("integration"));
    }

    @Test
    public void aNestedBindingKeepsTheOuterName() {
        start();
        RuntimeException e = new IllegalStateException();
        AtomicReference<Object> inner = new AtomicReference<Object>();
        AtomicReference<Object> unnamed = new AtomicReference<Object>();
        Object out = bindProducer(named("outer-0"), () -> {
            inner.set(bindProducer(named("inner-0"), publishing(sink())));
            unnamed.set(bindProducer(named(null), publishing(sink())));
            assertThrows(e, () -> bindProducer(named("failed-0"), failing(e)));
            return sink();
        });

        send(out);
        send(inner.get());
        send(unnamed.get());

        assertEquals(asList("outer-0", "inner-0", null), bindingNames("integration"));
    }

    // ---- switches ----

    @Test
    public void withoutSpringIntegrationSpansThereIsNoProducerAttribute() {
        start("integration.instrument", "no");
        Object out = bindProducer(named("out-0"), publishing(sink()));

        outer(() -> send(out));

        assertEquals(asList((Object) null), bindingNames("http"));
        for (String probe : PRODUCER_PROBES) {
            assertFalse(probe, registered(probe));
        }
        assertTrue(registered("STREAM_BIND_CONSUMER") && registered("STREAM_CONSUME"));
    }

    /** A known limit ({@code docs/install/probes/cloud.md}, Limits), not a wish. */
    @Test
    public void withoutTheSpringIntegrationModuleTheEnclosingSpanGetsTheProducerName() {
        leftOut = "spring/integration";
        start();
        assertFalse(f.createdModules().toString(), f.createdModules().contains(leftOut));
        Object out = bindProducer(named("out-0"), publishing(sink()));

        outer(() -> send(out));

        assertEquals(emptyList(), bindingNames("integration"));
        assertEquals(asList("out-0"), bindingNames("http"));
    }

    @Test
    public void withTheGroupOrTheTracerOffNoProbeIsRegistered() {
        for (String key : asList("cloud.instrument", "tracer")) {
            start(key, "no");
            assertFalse(key + ": " + f.sdefs().keySet(), f.sdefs().keySet().toString().contains("STREAM_"));
            stopAgent();
        }
    }
}
