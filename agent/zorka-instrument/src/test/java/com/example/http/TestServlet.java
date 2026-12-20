package com.example.http;

/** Instrumented fixture: a javax servlet whose {@code service} runs a body given by the test. */
public class TestServlet implements javax.servlet.Servlet {

    private final Runnable body;

    public TestServlet(Runnable body) {
        this.body = body;
    }

    @Override
    public void service(javax.servlet.ServletRequest req, javax.servlet.ServletResponse res) {
        if (body != null) {
            body.run();
        }
    }

    public String getServletInfo() {
        return "test servlet";
    }
}
