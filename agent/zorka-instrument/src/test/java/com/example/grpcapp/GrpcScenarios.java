package com.example.grpcapp;

import io.grpc.ClientCall;
import io.grpc.Context;
import io.grpc.Deadline;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptors;
import io.grpc.Status;
import io.grpc.internal.ClientCallImpl;
import io.grpc.internal.ManagedChannelImpl;
import io.grpc.internal.ServerCallImpl;
import io.grpc.internal.ServerStreamListener;
import io.grpc.internal.StreamListener;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

/**
 * gRPC calls through the fakes, as the transport and the stubs of grpc-java make them; the test reaches them through
 * {@code TransformingLoader.call} with JDK types only. The server's application work runs on an executor thread, as
 * in grpc-java; the transport events on the calling thread.
 */
public final class GrpcScenarios {

    public static final String SAY = "zorka.e2e.Echo/Say";

    private GrpcScenarios() {
    }

    /** Runs a task on a thread of its own and waits for it (an executor of one call). */
    static final Executor OTHER_THREAD = new Executor() {
        @Override
        public void execute(Runnable task) {
            final Throwable[] failure = new Throwable[1];
            Thread t = new Thread(() -> {
                try {
                    task.run();
                } catch (Throwable e) {
                    failure[0] = e;
                }
            }, "grpc-executor");
            t.start();
            try {
                t.join(10000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (failure[0] instanceof RuntimeException) {
                throw (RuntimeException) failure[0];
            }
            if (failure[0] != null) {
                throw new IllegalStateException(failure[0]);
            }
        }
    };

    private static Metadata metadata(Map<String, String> headers) {
        Metadata md = new Metadata();
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                md.put(Metadata.Key.of(e.getKey(), Metadata.ASCII_STRING_MARSHALLER), e.getValue());
            }
        }
        return md;
    }

    private static StreamListener.MessageProducer one(final String message) {
        return new StreamListener.MessageProducer() {
            private boolean done;

            @Override
            public Object next() {
                if (done) {
                    return null;
                }
                done = true;
                return message;
            }
        };
    }

    /**
     * A unary server call through two wrapping interceptors: the service closes it with {@code code}; the transport
     * then reports {@code closed(OK)}.
     *
     * @return {@code code} the status the call was closed with
     */
    public static Map<String, Object> serverUnary(String code, Map<String, String> headers) {
        ServerCallImpl<String, String> call = new ServerCallImpl<String, String>(
            MethodDescriptor.<String, String>create(SAY), Context.ROOT);
        final ServerStreamListener sl = startServerCall(call, Status.fromCode(Status.Code.valueOf(code)), headers,
            null);
        OTHER_THREAD.execute(() -> {
            sl.onReady();
            sl.messagesAvailable(one("hello"));
            sl.halfClosed();
        });
        sl.closed(Status.OK);
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        ret.put("code", call.closedWith() != null ? call.closedWith().getCode().name() : null);
        ret.put("sent", new ArrayList<Object>(call.sent()));
        return ret;
    }

    /**
     * A call that the client cancels while the service runs ({@code deadline}: after the deadline of the call's
     * context expired): the context is cancelled first, the service then completes with {@code close(OK)}, and the
     * transport reports {@code closed(CANCELLED)} last, as research/grpc-late-starts.md describes.
     */
    public static Map<String, Object> serverCancelled(boolean deadline) {
        Context ctx = deadline ? Context.ROOT.withDeadline(Deadline.after(-1, TimeUnit.MILLISECONDS)) : Context.ROOT;
        final ServerCallImpl<String, String> call = new ServerCallImpl<String, String>(
            MethodDescriptor.<String, String>create(SAY), ctx);
        final ServerStreamListener sl = startServerCall(call, Status.OK, null, null);
        OTHER_THREAD.execute(() -> {
            sl.messagesAvailable(one("hello"));
            call.cancelledByTransport();
            sl.halfClosed();
        });
        sl.closed(Status.CANCELLED);
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        ret.put("code", call.closedWith() != null ? call.closedWith().getCode().name() : null);
        return ret;
    }

    /** A handler that throws out of {@code startCall}; the exception reaches the caller. */
    public static void serverStartThrows(RuntimeException e) {
        ServerCallImpl<String, String> call = new ServerCallImpl<String, String>(
            MethodDescriptor.<String, String>create(SAY), Context.ROOT);
        startServerCall(call, Status.OK, null, e);
    }

    private static ServerStreamListener startServerCall(ServerCallImpl<String, String> call, Status status,
                                                        Map<String, String> headers, RuntimeException startFailure) {
        ServerCallHandler<String, String> handler = ServerInterceptors.interceptHandler(
            new UnaryHandler(new EchoService(), status, startFailure),
            new WrappingServerInterceptor(), new WrappingServerInterceptor());
        ServerCall.Listener<String> listener = handler.startCall(call, metadata(headers));
        return call.newServerStreamListener(listener);
    }

    /**
     * A client call through two forwarding calls (the inner one puts {@code appHeaders} into the metadata), closed by
     * the transport with {@code code} on another thread.
     *
     * @return {@code headers}: name to every value of the metadata the real call was started with; {@code code}: the
     *         status the stub's listener got
     */
    public static Map<String, Object> clientUnary(String code, Map<String, String> preset, String[] appHeader)
        throws InterruptedException {
        final ClientCallImpl<String, String> real = new ClientCallImpl<String, String>(
            MethodDescriptor.<String, String>create(SAY));
        ClientCall<String, String> call = new WrappingClientCall<String, String>(
            new WrappingClientCall<String, String>(real, appHeader));
        ResponseListener listener = new ResponseListener();
        call.start(listener, metadata(preset));
        call.sendMessage("hello");
        call.halfClose();
        final Status status = Status.fromCode(Status.Code.valueOf(code));
        OTHER_THREAD.execute(() -> real.closeFromTransport(status));
        return clientResult(real, listener);
    }

    /**
     * A client call on a channel whose name resolution is pending: the stub starts a {@code PendingCall}; the real
     * call is started later on another thread, with a {@code DelayedListener} wrapping the stub's listener.
     */
    public static Map<String, Object> clientDelayed() throws InterruptedException {
        final ClientCallImpl<String, String> real = new ClientCallImpl<String, String>(
            MethodDescriptor.<String, String>create(SAY));
        ManagedChannelImpl.RealChannel.PendingCall<String, String> pending =
            new ManagedChannelImpl.RealChannel.PendingCall<String, String>(
                MethodDescriptor.<String, String>create(SAY), OTHER_THREAD);
        ClientCall<String, String> call = new WrappingClientCall<String, String>(pending);
        ResponseListener listener = new ResponseListener();
        call.start(listener, new Metadata());
        pending.setCall(real);
        if (!real.started()) {
            throw new IllegalStateException("real call not started");
        }
        OTHER_THREAD.execute(() -> real.closeFromTransport(Status.OK));
        return clientResult(real, listener);
    }

    /** A client call whose transport fails in {@code start}; the exception reaches the caller. */
    public static void clientStartThrows(RuntimeException e) {
        ClientCallImpl<String, String> real = new ClientCallImpl<String, String>(
            MethodDescriptor.<String, String>create(SAY), e);
        new WrappingClientCall<String, String>(real).start(new ResponseListener(), new Metadata());
    }

    /**
     * Calls whose application objects fail every agent access: metadata whose {@code get} and {@code put} throw, a
     * descriptor whose name throws, a status whose code throws; one server and one client call.
     *
     * @return {@code server}: what the server call sent; {@code serverStatus}, {@code clientStatus}: true when the
     *         status the application closed with is the one the other side got
     */
    public static Map<String, Object> hostileCalls() throws InterruptedException {
        final Status hostile = Status.hostile();
        ServerCallImpl<String, String> call = new ServerCallImpl<String, String>(
            MethodDescriptor.<String, String>create(null), Context.ROOT);
        ServerCallHandler<String, String> handler = ServerInterceptors.interceptHandler(
            new UnaryHandler(new EchoService(), Status.OK, null), new WrappingServerInterceptor());
        final ServerStreamListener sl = call.newServerStreamListener(handler.startCall(call, Metadata.hostile()));
        OTHER_THREAD.execute(() -> {
            sl.messagesAvailable(one("hello"));
            sl.halfClosed();
        });
        sl.closed(hostile);

        final ClientCallImpl<String, String> real = new ClientCallImpl<String, String>(
            MethodDescriptor.<String, String>create(null));
        ResponseListener listener = new ResponseListener();
        new WrappingClientCall<String, String>(real).start(listener, Metadata.hostile());
        OTHER_THREAD.execute(() -> real.closeFromTransport(hostile));

        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        ret.put("server", new ArrayList<Object>(call.sent()));
        ret.put("serverStatus", call.closedWith() == Status.OK);
        ret.put("clientStatus", listener.await() == hostile);
        return ret;
    }

    private static Map<String, Object> clientResult(ClientCallImpl<String, String> real, ResponseListener listener)
        throws InterruptedException {
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        ret.put("code", listener.await().getCode().name());
        Map<String, List<String>> headers = new LinkedHashMap<String, List<String>>();
        Metadata md = real.startedWith();
        for (String k : md.keys()) {
            headers.put(k, md.all(k));
        }
        ret.put("headers", headers);
        return ret;
    }
}
