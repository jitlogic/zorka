package com.example.grpcapp;

import io.grpc.ClientCall;
import io.grpc.ForwardingClientCall;
import io.grpc.ForwardingClientCallListener;
import io.grpc.Metadata;

/**
 * What an application client interceptor returns: a forwarding call that wraps the listener too. With
 * {@code header} set it puts that header into the metadata, after the agent's injection (outermost call first).
 */
public class WrappingClientCall<ReqT, RespT> extends ForwardingClientCall.SimpleForwardingClientCall<ReqT, RespT> {

    private final String[] header;

    public WrappingClientCall(ClientCall<ReqT, RespT> delegate, String... header) {
        super(delegate);
        this.header = header;
    }

    @Override
    public void start(Listener<RespT> responseListener, Metadata headers) {
        if (header.length == 2) {
            headers.put(Metadata.Key.of(header[0], Metadata.ASCII_STRING_MARSHALLER), header[1]);
        }
        super.start(new ForwardingClientCallListener.SimpleForwardingClientCallListener<RespT>(responseListener) {
        }, headers);
    }
}
