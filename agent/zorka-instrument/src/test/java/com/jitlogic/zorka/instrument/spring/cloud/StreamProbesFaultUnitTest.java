package com.jitlogic.zorka.instrument.spring.cloud;

import com.jitlogic.zorka.core.spy.SpyDefinition;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.messaging.MessageChannel;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static java.util.Arrays.asList;
import static java.util.Collections.nCopies;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

/**
 * The Stream Probes through the fake binder with objects that throw or give nulls wherever only the agent reads them:
 * bindings, sends and receives return and throw the same objects as without the agent, and no processor throws.
 */
public class StreamProbesFaultUnitTest extends StreamTestBase {

    private static final Supplier<String> HOSTILE = failing(new UnsupportedOperationException("read by the agent"));
    /** Names that throw, names that are null, and null properties. */
    private static final List<Supplier<String>> NAMES = asList(HOSTILE, named(null), null);

    private final AtomicInteger received = new AtomicInteger();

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
