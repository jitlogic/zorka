package reactor.netty.http;

import reactor.netty.Connection;
import reactor.netty.ConnectionObserver;
import reactor.netty.channel.ChannelOperations;

/** Test stub under Reactor Netty's name. */
public class HttpOperations extends ChannelOperations {

    private volatile boolean sentHeaders;

    protected HttpOperations(Connection connection, ConnectionObserver listener) {
        super(connection, listener);
    }

    protected HttpOperations(HttpOperations replaced) {
        super(replaced);
    }

    public final boolean hasSentHeaders() {
        return sentHeaders;
    }

    public void markSentHeaders() {
        sentHeaders = true;
    }
}
