package com.example.grpcapp;

import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.Status;

/**
 * Handler of a unary method, as grpc-java's {@code ServerCalls.UnaryServerCallHandler}: the service method runs on
 * half-close and the call is closed with the given status there (inside {@code halfClosed}).
 */
public class UnaryHandler implements ServerCallHandler<String, String> {

    private final EchoService service;
    private final Status status;
    private final RuntimeException startFailure;

    public UnaryHandler(EchoService service, Status status, RuntimeException startFailure) {
        this.service = service;
        this.status = status;
        this.startFailure = startFailure;
    }

    @Override
    public ServerCall.Listener<String> startCall(final ServerCall<String, String> call, Metadata headers) {
        if (startFailure != null) {
            throw startFailure;
        }
        call.request(2);
        return new ServerCall.Listener<String>() {
            private String request;

            @Override
            public void onMessage(String message) {
                request = message;
            }

            @Override
            public void onHalfClose() {
                if (status.isOk()) {
                    call.sendMessage(service.say(request));
                }
                call.close(status, new Metadata());
            }
        };
    }
}
