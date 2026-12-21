package reactor.netty.http.client;

/** Test stub under Reactor Netty's name: the redirect signal of a 3xx response that is followed. */
final class RedirectClientException extends RuntimeException {

    final String location;

    RedirectClientException(String location) {
        super("redirect", null, false, false);
        this.location = location;
    }
}
