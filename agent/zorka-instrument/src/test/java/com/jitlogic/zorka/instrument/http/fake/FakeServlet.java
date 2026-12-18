package com.jitlogic.zorka.instrument.http.fake;

/** Stands in for a {@code javax.servlet.Servlet}. */
public class FakeServlet {

    public String getServletInfo() {
        return "fake servlet";
    }
}
