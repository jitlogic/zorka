package com.jitlogic.zorka.instrument.http;

/** Package-private state of {@link HttpModule} for tests in other packages (the servlet container contracts). */
public final class HttpTestAccess {

    private HttpTestAccess() {
    }

    /** @return keys held by the server request registry */
    public static int registrySize(HttpModule http) {
        return http.registry().size();
    }

    /** @return true when the calling thread is bound to a server request (open or not) */
    public static boolean threadBound(HttpModule http) {
        return http.threadBound();
    }
}
