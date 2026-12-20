package com.jitlogic.zorka.instrument.apache.fake;

/** Stands in for httpclient 4.x {@code HttpHost}. */
public class FakeHc4Host {

    public String getHostName() {
        return "shop.example.com";
    }

    public int getPort() {
        return 8443;
    }

    public String getSchemeName() {
        return "https";
    }

    public String toURI() {
        return "https://shop.example.com:8443";
    }
}
