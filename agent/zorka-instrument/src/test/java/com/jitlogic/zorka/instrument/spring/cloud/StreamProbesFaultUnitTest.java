package com.jitlogic.zorka.instrument.spring.cloud;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.instrument.test.support.FaultValues;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.messaging.MessageChannel;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static java.util.Arrays.asList;
import static java.util.Collections.nCopies;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The Stream Probes through the fake binder with objects that throw or give nulls wherever only the agent reads them:
 * bindings, sends and receives return and throw the same objects as without the agent, and no processor throws.
 */
public class StreamProbesFaultUnitTest extends StreamTestBase {

    private static final Supplier<String> HOSTILE = failing(new UnsupportedOperationException("read by the agent"));
    /** Names that throw, names that are null, and null properties. */
    private static final List<Supplier<String>> NAMES = asList(HOSTILE, named(null), null);

    private final AtomicInteger received = new AtomicInteger();

    /** An endpoint whose output channel throws on {@code toString}, {@code hashCode} and {@code equals}. */
    public static final class HostileChannelEndpoint {
        public Object getOutputChannel() {
            return new FaultValues.HostileObject();
        }
    }

    @Before
    public void setUp() {
        start();
    }

    @After
    public void noProcessorThrew() {
        for (SpyDefinition sdef : f.sdefs().values()) {
            if (sdef.getFaults() != null) {
                assertEquals(sdef.getName(), 0L, sdef.getFaults().errors());
            }
        }
    }

    @Test
    public void bindingsWithoutAReadableNameWork() {
        // something is bound, so that the send and receive Probes look up
        bindConsumer(channel(), named("in-0"), sink());
        bindProducer(named("out-0"), publishing(sink()));

        for (Supplier<String> name : NAMES) {
            Object in = bindConsumer(channel(), name, m -> received.incrementAndGet());
            Object out = bindProducer(name, publishing(m -> received.incrementAndGet()));
            assertNotNull(in);
            assertNotNull(out);
            outer(() -> {
                deliver(in);
                send(out);
            });
        }

        assertEquals(6, received.get());
        assertEquals(nCopies(3, null), bindingNames("http"));
        assertEquals(nCopies(3, null), bindingNames("integration"));
    }

    @Test
    public void channelsThatCannotBeReadSetNothing() {
        bindConsumer(channel(), named("in-0"), sink());
        assertNotNull(bindConsumer(null, named("in-1"), sink()));
        Supplier<MessageChannel> hostile = failing(new UnsupportedOperationException("read by the agent"));
        for (Supplier<MessageChannel> channel : asList(hostile, (Supplier<MessageChannel>) () -> null)) {
            Object in = endpoint(channel, m -> received.incrementAndGet());
            outer(() -> deliver(in));
        }

        assertEquals(2, received.get());
        assertEquals(nCopies(2, null), bindingNames("http"));
    }

    @Test
    public void lookupsOfForeignObjectsSetNothing() {
        // something is bound, so that both lookup chains go on to read THIS
        Object in = bindConsumer(channel(), named("in-0"), m -> received.incrementAndGet());
        Object out = bindProducer(named("out-0"), publishing(m -> received.incrementAndGet()));

        outer(() -> {
            assertTrue("outside a trace the chains stop before THIS", f.agent().getTracerLib().inTrace());
            for (String probe : asList("STREAM_CONSUME", "STREAM_PRODUCE")) {
                for (Object thiz : asList(new Object(), new FaultValues.HostileObject(),
                        new HostileChannelEndpoint())) {
                    Map<String, Object> rec = new HashMap<String, Object>();
                    rec.put("THIS", thiz);
                    assertNull(probe + " " + thiz.getClass(), f.run(probe, rec, Spy.ON_ENTER));
                }
            }
        });
        outer(() -> {
            deliver(in);
            send(out);
        });

        assertEquals(2, received.get());
        assertEquals(asList(null, "in-0"), bindingNames("http"));
        assertEquals(asList("out-0"), bindingNames("integration"));
    }

    @Test
    public void theExceptionsOfTheApplicationPass() {
        RuntimeException e = new IllegalStateException();
        for (Supplier<String> name : NAMES) {
            assertThrows(e, () -> bindProducer(name, failing(e)));
            Object in = bindConsumer(channel(), name, m -> {
                throw e;
            });
            Object out = bindProducer(name, publishing(m -> {
                throw e;
            }));
            assertThrows(e, () -> deliver(in));
            assertThrows(e, () -> send(out));
        }
    }
}
