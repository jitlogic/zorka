package com.example.okhttp;

import com.jitlogic.zorka.instrument.test.support.InjectedFault;
import okhttp3.Protocol;
import okhttp3.Response;

/** An OkHttp response whose getters throw. */
public class HostileResponse extends Response {

    public HostileResponse() {
        super(null, 200, Protocol.HTTP_1_1);
    }

    @Override
    public int code() {
        throw new InjectedFault("HostileResponse.code");
    }

    @Override
    public Protocol protocol() {
        throw new InjectedFault("HostileResponse.protocol");
    }
}
