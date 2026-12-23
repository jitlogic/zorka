package feign;

/** Test stub named as OpenFeign's request, with the members the agent reads through Dyn. */
public class Request {

    public enum HttpMethod { GET, POST }

    public static class Options {
    }

    private final HttpMethod httpMethod;
    private final String url;
    private final RequestTemplate requestTemplate;

    public Request(HttpMethod httpMethod, String url, RequestTemplate requestTemplate) {
        this.httpMethod = httpMethod;
        this.url = url;
        this.requestTemplate = requestTemplate;
    }

    public HttpMethod httpMethod() {
        return httpMethod;
    }

    public String url() {
        return url;
    }

    public RequestTemplate requestTemplate() {
        return requestTemplate;
    }
}
