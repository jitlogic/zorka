package com.example.feignapp;

import feign.Client;
import feign.Request;
import feign.Response;

import java.io.IOException;

/** Instrumented fixture: a Feign client around another one, as Spring Cloud LoadBalancer's. */
public class DelegatingClient implements Client {

    private final Client delegate;

    public DelegatingClient(Client delegate) {
        this.delegate = delegate;
    }

    @Override
    public Response execute(Request request, Request.Options options) throws IOException {
        return delegate.execute(request, options);
    }
}
