package com.example.http;

import java.util.LinkedHashMap;
import java.util.Map;

/** A javax and jakarta servlet response (stubs) with the getters the agent reads through Dyn. Not instrumented. */
public class TestResponse implements javax.servlet.ServletResponse, jakarta.servlet.ServletResponse {

    private int status;
    private final Map<String, String> headers = new LinkedHashMap<String, String>();

    public TestResponse(int status) {
        this.status = status;
    }

    public int getStatus() {
        return status;
    }

    public void setStatus(int status) {
        this.status = status;
    }

    public String getHeader(String name) {
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (e.getKey().equalsIgnoreCase(name)) {
                return e.getValue();
            }
        }
        return null;
    }
}
