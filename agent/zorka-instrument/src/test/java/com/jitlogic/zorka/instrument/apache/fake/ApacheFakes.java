package com.jitlogic.zorka.instrument.apache.fake;

import java.util.ArrayList;
import java.util.List;

/**
 * Duck-typed stand-ins for the objects the Apache HttpClient Probes read, named as the library's classes
 * (httpclient 4.x, httpcomponents 5.x, HttpAsyncClient 4.x). Only the getters the Probes use.
 */
public final class ApacheFakes {

    private ApacheFakes() {
    }

    /** A header. */
    public static class Header {
        private final String name;
        private final String value;

        public Header(String name, String value) {
            this.name = name;
            this.value = value;
        }

        public String getName() {
            return name;
        }

        public String getValue() {
            return value;
        }
    }

    /** Message headers: {@code getFirstHeader} (case-insensitive), {@code addHeader(String, Object)}. */
    public static class Message {
        public final List<Header> headers = new ArrayList<Header>();
        private boolean readOnly;

        public Message header(String name, String value) {
            headers.add(new Header(name, value));
            return this;
        }

        public Message readOnly() {
            readOnly = true;
            return this;
        }

        public Header getFirstHeader(String name) {
            for (Header h : headers) {
                if (h.getName().equalsIgnoreCase(name)) {
                    return h;
                }
            }
            return null;
        }

        public void addHeader(String name, Object value) {
            if (readOnly) {
                throw new IllegalStateException("read-only message");
            }
            headers.add(new Header(name, String.valueOf(value)));
        }

        /** @return the value of the first header of that name, or null */
        public String value(String name) {
            Header h = getFirstHeader(name);
            return h != null ? h.getValue() : null;
        }
    }

    /** httpclient 4.x / HttpAsyncClient 4.x {@code HttpHost}. */
    public static class Hc4Host {
        private final String scheme;
        private final String host;
        private final int port;

        public Hc4Host(String scheme, String host, int port) {
            this.scheme = scheme;
            this.host = host;
            this.port = port;
        }

        public String getHostName() {
            return host;
        }

        public int getPort() {
            return port;
        }

        public String getSchemeName() {
            return scheme;
        }

        public String toURI() {
            return scheme + "://" + host + (port >= 0 ? ":" + port : "");
        }
    }

    /** httpclient 4.x {@code HttpRequest}: {@code getRequestLine()}. */
    public static class Hc4Request extends Message {
        private final String method;
        private final String uri;

        public Hc4Request(String method, String uri) {
            this.method = method;
            this.uri = uri;
        }

        public RequestLine getRequestLine() {
            return new RequestLine(method, uri);
        }
    }

    /** httpclient 4.x {@code HttpRoute}: {@code getTargetHost()}, with the scheme's default port filled in (4.4+). */
    public static class Hc4Route {
        private final Hc4Host targetHost;

        public Hc4Route(Hc4Host target) {
            this.targetHost = target.getPort() >= 0 ? target
                : new Hc4Host(target.getSchemeName(), target.getHostName(), "https".equals(target.getSchemeName()) ? 443 : 80);
        }

        public Hc4Host getTargetHost() {
            return targetHost;
        }
    }

    /** {@code RequestLine}. */
    public static class RequestLine {
        private final String method;
        private final String uri;

        RequestLine(String method, String uri) {
            this.method = method;
            this.uri = uri;
        }

        public String getMethod() {
            return method;
        }

        public String getUri() {
            return uri;
        }
    }

    /** httpclient 4.x {@code RoutedRequest}: {@code getRequest()} and {@code getRoute()}. */
    public static class Hc4RoutedRequest {
        private final Object request;
        private final Hc4Route route;

        public Hc4RoutedRequest(Object request, Hc4Route route) {
            this.request = request;
            this.route = route;
        }

        public Hc4Route getRoute() {
            return route;
        }

        public Object getRequest() {
            return request;
        }
    }

    /** httpclient 4.x {@code HttpResponse}: {@code getStatusLine()}. */
    public static class Hc4Response extends Message {
        private final int status;

        public Hc4Response(int status) {
            this.status = status;
        }

        public StatusLine getStatusLine() {
            return new StatusLine(status);
        }
    }

    /** {@code StatusLine}. */
    public static class StatusLine {
        private final int status;

        StatusLine(int status) {
            this.status = status;
        }

        public int getStatusCode() {
            return status;
        }
    }

    /** httpcomponents 5.x {@code HttpHost}. */
    public static class Hc5Host extends Hc4Host {
        public Hc5Host(String scheme, String host, int port) {
            super(scheme, host, port);
        }
    }

    /** httpcomponents 5.x {@code HttpRequest}: {@code getMethod/getScheme/getAuthority/getPath}. */
    public static class Hc5Request extends Message {
        private final String method;
        private final String scheme;
        private final String authority;
        private final String path;

        public Hc5Request(String method, String scheme, String authority, String path) {
            this.method = method;
            this.scheme = scheme;
            this.authority = authority;
            this.path = path;
        }

        public String getMethod() {
            return method;
        }

        public String getScheme() {
            return scheme;
        }

        public String getAuthority() {
            return authority;
        }

        public String getPath() {
            return path;
        }
    }

    /** httpcomponents 5.x {@code HttpResponse}: {@code getCode()}, {@code getVersion()}. */
    public static class Hc5Response extends Message implements org.apache.hc.core5.http.HttpResponse {
        private final int code;
        private final String version;

        public Hc5Response(int code, String version) {
            this.code = code;
            this.version = version;
        }

        public int getCode() {
            return code;
        }

        public String getVersion() {
            return version;
        }
    }

    /** httpcomponents 5.x {@code AsyncExecChain.Scope}: public final fields. */
    public static class Hc5Scope {
        public final Object originalRequest;
        public final Object cancellableDependency;
        public final Route route;

        public Hc5Scope(Object originalRequest, Object future, Hc5Host target) {
            this.originalRequest = originalRequest;
            this.cancellableDependency = future;
            this.route = new Route(target);
        }
    }

    /** {@code HttpRoute}. */
    public static class Route {
        public final Hc5Host targetHost;

        Route(Hc5Host targetHost) {
            this.targetHost = targetHost;
        }
    }

    /** An application object with a {@code code} of its own (a parsed JSON body, a DTO): no HTTP response. */
    public static class CodeDto {
        private final int code;

        public CodeDto(int code) {
            this.code = code;
        }

        public int getCode() {
            return code;
        }
    }

    /** A future (httpcore {@code BasicFuture}): identity only. */
    public static class Future {
    }

    /** HttpAsyncClient 4.x {@code DefaultClientExchangeHandlerImpl}: the private field {@code resultFuture}. */
    public static class Hc4Handler {
        private final Future resultFuture;

        public Hc4Handler(Future resultFuture) {
            this.resultFuture = resultFuture;
        }
    }

    /** HttpAsyncClient 4.x {@code BasicAsyncRequestProducer}: private fields {@code target} and {@code request}. */
    public static class Hc4Producer {
        private final Hc4Host target;
        private final Object request;

        public Hc4Producer(Hc4Host target, Object request) {
            this.target = target;
            this.request = request;
        }
    }

    /** HttpAsyncClient 4.x {@code MinimalClientExchangeHandlerImpl}: private {@code resultFuture}, {@code requestProducer}. */
    public static class Hc4MinimalHandler {
        private final Future resultFuture;
        private final Hc4Producer requestProducer;

        public Hc4MinimalHandler(Future resultFuture, Hc4Producer requestProducer) {
            this.resultFuture = resultFuture;
            this.requestProducer = requestProducer;
        }
    }

    /** httpcore 5 {@code BasicRequestProducer}: the private field {@code request}. */
    public static class Hc5Producer {
        private final Object request;

        public Hc5Producer(Object request) {
            this.request = request;
        }
    }

    /** The callback {@code AbstractMinimalHttpAsyncClientBase.doExecute} makes: its captured future {@code val$future}. */
    public static class MinimalCallback {
        final Object val$future;

        public MinimalCallback(Object future) {
            this.val$future = future;
        }
    }

    /** httpcore 5 {@code BasicClientExchangeHandler}: private {@code requestProducer} and {@code resultCallback}. */
    public static class Hc5ExchangeHandler implements org.apache.hc.core5.http.nio.AsyncClientExchangeHandler {
        private final Object requestProducer;
        private final Object resultCallback;

        public Hc5ExchangeHandler(Object requestProducer, Object resultCallback) {
            this.requestProducer = requestProducer;
            this.resultCallback = resultCallback;
        }
    }
}
