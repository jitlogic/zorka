package org.apache.catalina.core;

/**
 * Test stub under Tomcat's name ({@code CATALINA_ASYNC_*} hook it): the async context of a connector request held in
 * the private field {@code request}, as Tomcat's.
 */
public class AsyncContextImpl {

    private final Object request;

    public AsyncContextImpl(Object request) {
        this.request = request;
    }

    public void fireOnComplete() {
        // listeners
    }

    protected boolean timeout() {
        return true;
    }

    private Runnable errorPage;

    /** {@code setErrorState} runs {@code errorPage} (Tomcat's error page forward when no listener ended it). */
    public void errorPage(Runnable errorPage) {
        this.errorPage = errorPage;
    }

    public void setErrorState(Throwable t, boolean fireOnError) {
        if (errorPage != null) {
            errorPage.run();
        }
    }
}
