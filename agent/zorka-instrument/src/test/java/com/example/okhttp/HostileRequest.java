package com.example.okhttp;

import com.jitlogic.zorka.instrument.test.support.InjectedFault;
import okhttp3.HttpUrl;
import okhttp3.Request;

/** An OkHttp request whose getters throw (its builder still works, as OkHttp's own code needs it). */
public class HostileRequest extends Request {

    public HostileRequest() {
        super("GET", "http://svc/a");
    }

    @Override
    public String method() {
        throw new InjectedFault("HostileRequest.method");
    }

    @Override
    public HttpUrl url() {
        throw new InjectedFault("HostileRequest.url");
    }

    @Override
    public String header(String name) {
        throw new InjectedFault("HostileRequest.header");
    }
}
