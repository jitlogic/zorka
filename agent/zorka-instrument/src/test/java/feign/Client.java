package feign;

import java.io.IOException;

/** Test stub named as OpenFeign's HTTP client interface, unchanged in feign-core 12.5 to 13.17. */
public interface Client {
    Response execute(Request request, Request.Options options) throws IOException;
}
