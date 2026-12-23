package com.example.feignapp;

import feign.AsyncClient;
import feign.Client;
import feign.Request;
import feign.Response;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/** Instrumented fixture: a sync and async client in one class, as {@code feign.http2client.Http2Client}. */
public class BothClient implements Client, AsyncClient<Object> {

    @Override
    public Response execute(Request request, Request.Options options) {
        return new Response(200);
    }

    @Override
    public CompletableFuture<Response> execute(Request request, Request.Options options, Optional<Object> context) {
        return CompletableFuture.completedFuture(new Response(200));
    }
}
