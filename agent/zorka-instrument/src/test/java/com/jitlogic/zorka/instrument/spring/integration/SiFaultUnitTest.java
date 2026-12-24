package com.jitlogic.zorka.instrument.spring.integration;

import com.example.siapp.OrderGateway;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import org.aopalliance.intercept.MethodInvocation;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageHeaders;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * The Probes of {@code spring/integration} through the instrumented fakes with objects that throw or give nulls
 * wherever only the agent reads them: calls return and throw the same objects as without the agent, no processor
 * throws, and every Span is still begun and ended.
 */
public class SiFaultUnitTest extends SiTestBase {

    private static final Supplier<String> HOSTILE = failing(new UnsupportedOperationException("read by the agent"));
    private static final List<Supplier<String>> NAMES = Arrays.asList(HOSTILE, named(null));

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

    private static Message<Object> messageOf(Supplier<MessageHeaders> headers) {
        return new Message<Object>() {
            @Override
            public Object getPayload() {
                throw new UnsupportedOperationException();
            }

            @Override
            public MessageHeaders getHeaders() {
                return headers.get();
            }
        };
    }

    @Test
    public void componentsWithoutAReadableNameAreSpansWithoutAttributes() {
        Object reply = new Object();
        Message<?> polled = message();
        for (Supplier<String> name : NAMES) {
            app.call(APP, "handle", name, name, message(), NOTHING);
            app.call(APP, "produce", name, message(), (Consumer<Message<?>>) m -> { });
            assertSame(reply, app.call(APP, "exchange", "sendAndReceive", name, "payload",
                (Function<Object, Object>) r -> reply));
            assertSame(reply, invoke(name, invocation("process"), () -> reply));
            assertSame(polled, app.call(APP, "poll", name, (Supplier<Message<?>>) () -> polled,
                (Consumer<Message<?>>) m -> { }));
        }

        assertEquals(10, spans().size());
        spans().forEach(s -> assertNull(attr(s, ENDPOINT)));
        assertEquals(2, metric("integration.handler.calls[]"));
        assertEquals(2, metric("integration.poll.count[]"));
    }

    @Test
    public void timeoutsOfAnUnnamedGatewayAreCounted() {
        assertNull(invoke(HOSTILE, invocation("process"), () -> null));
        assertNull(app.call(APP, "exchange", "sendAndReceive", HOSTILE, null, (Function<Object, Object>) r -> null));

        assertEquals(2, metric("integration.gateway.count[]"));
        spans().forEach(s -> assertEquals("reply_timeout", attr(s, "error.type")));
    }

    @Test
    public void messagesWithoutReadableHeadersStartATrace() {
        List<Message<Object>> messages = Arrays.asList(
            null,
            messageOf(() -> null),
            messageOf(failing(new UnsupportedOperationException())),
            message("traceparent", failing(new UnsupportedOperationException()), "b3", new byte[]{(byte) 0xff, 0}),
            message("traceparent", new Object() {
                @Override
                public String toString() {
                    throw new UnsupportedOperationException();
                }
            }),
            message("traceparent", "", "b3", "x", "uber-trace-id", Collections.emptyList()));
        for (Message<Object> m : messages) {
            produce("in", m, NOTHING);
            assertEquals("ok", exchange("sendAndReceive", "jms.in", m, () -> "ok"));
        }

        assertEquals(12, spans().size());
        spans().forEach(s -> assertNull(ctx(s).getParentIdHex()));
    }

    @Test
    public void anInvocationWithoutAReadableMethodIsASpanWithoutOne() {
        MethodInvocation hostile = new MethodInvocation() {
            private int calls;

            @Override
            public Method getMethod() {
                // the first call is the agent's, before the method runs
                if (calls++ == 0) {
                    throw new UnsupportedOperationException();
                }
                return OrderGateway.class.getMethods()[0];
            }

            @Override
            public Object[] getArguments() {
                return null;
            }

            @Override
            public Object proceed() {
                return null;
            }
        };
        invoke(named("orderGateway"), hostile, () -> null);
        invoke(named("orderGateway"), invocation((Method) null), () -> null);
        invoke(named("orderGateway"), null, () -> null);

        assertEquals(3, spans().size());
        spans().forEach(s -> assertNull(attr(s, "code.function.name")));
        assertEquals("nobody knows whether a reply was due", 0, metric("integration.gateway.count[]"));
    }

    @Test
    public void unreadableCausesEndTheWalk() {
        RuntimeException hostile = new RuntimeException() {
            @Override
            public synchronized Throwable getCause() {
                throw new UnsupportedOperationException();
            }
        };
        RuntimeException self = new IllegalStateException() {
            @Override
            public synchronized Throwable getCause() {
                return this;
            }
        };
        RuntimeException first = new IllegalStateException();
        first.initCause(new IllegalArgumentException(first));
        for (RuntimeException e : Arrays.asList(hostile, self, first)) {
            Runnable fail = () -> {
                throw e;
            };
            assertThrows(e, () -> handle("orders", fail));
            assertThrows(e, () -> produce("in", message(), fail));
            assertThrows(e, () -> exchange("send", "jms.in", "payload", failing(e)));
            assertThrows(e, () -> invoke("process", failing(e)));
            assertThrows(e, () -> poll("files", failing(e), NOTHING));
        }

        assertEquals(15, spans().size());
        spans().forEach(s -> assertTrue(isError(s) && attr(s, "error.type") != null));
        assertEquals(3, metric("integration.handler.errors[orders]"));
        assertEquals(0, metric("integration.gateway.count[]"));
    }
}
