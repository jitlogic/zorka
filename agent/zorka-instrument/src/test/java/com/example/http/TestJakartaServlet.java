package com.example.http;

/** Instrumented fixture: a jakarta servlet whose {@code service} runs a body given by the test. */
public class TestJakartaServlet implements jakarta.servlet.Servlet {

    private final Runnable body;

    public TestJakartaServlet(Runnable body) {
        this.body = body;
    }

    @Override
    public void service(jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res) {
        if (body != null) {
            body.run();
        }
    }
}
