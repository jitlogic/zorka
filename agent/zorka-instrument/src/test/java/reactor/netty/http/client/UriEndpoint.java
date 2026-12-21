package reactor.netty.http.client;

import java.net.URI;

/** Test stub under Reactor Netty's name (package-private): the fields the Probes read. */
final class UriEndpoint {

    final String scheme;
    final String host;
    final int port;
    final String pathAndQuery;

    UriEndpoint(String uri) {
        URI u = URI.create(uri);
        this.scheme = u.getScheme();
        this.host = u.getHost();
        this.port = u.getPort() >= 0 ? u.getPort() : "https".equals(u.getScheme()) ? 443 : 80;
        this.pathAndQuery = u.getRawPath() + (u.getRawQuery() != null ? "?" + u.getRawQuery() : "");
    }
}
