package com.example.grpcapp;

/** The service method of the fake gRPC application: what the resumed child Span's Call Tree must show. */
public class EchoService {

    public String say(String request) {
        return "echo " + request;
    }
}
