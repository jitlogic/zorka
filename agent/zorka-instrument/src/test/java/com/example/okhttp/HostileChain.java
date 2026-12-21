package com.example.okhttp;

import com.jitlogic.zorka.instrument.test.support.InjectedFault;
import okhttp3.Call;
import okhttp3.Interceptor;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;

/** An interceptor chain whose {@code call()} (read only by the agent) throws; it answers each request with 200. */
public class HostileChain implements Interceptor.Chain {
    public Request proceeded;

    @Override
    public Request request() {
        return new Request("GET", "http://svc/a");
    }

    @Override
    public Call call() {
        throw new InjectedFault("HostileChain.call");
    }

    @Override
    public Response proceed(Request request) {
        proceeded = request;
        return new Response(request, 200, Protocol.HTTP_1_1);
    }
}
