package reactor.netty;

/** Test stub under Reactor Netty's name: the server's request handler is reached through it. */
public interface ConnectionObserver {

    void onStateChange(Connection connection, Object newState);
}
