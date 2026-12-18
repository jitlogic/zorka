package com.jitlogic.zico.store.elastic.client;

/** Failure of an Elasticsearch request. Messages name method and path, never bodies or credentials. */
public class ElasticException extends RuntimeException {

    private final int status;
    private final String errorType;
    private final String reason;
    private final String method;
    private final String path;

    /**
     * @param status    HTTP status, 0 for an I/O error or timeout
     * @param errorType {@code error.type} of the Elasticsearch error body, or null
     * @param reason    {@code error.reason} (or truncated raw body, or I/O message), or null
     */
    public ElasticException(
            int status, String errorType, String reason, String method, String path, Throwable cause) {
        super(describe(status, errorType, reason, method, path), cause);
        this.status = status;
        this.errorType = errorType;
        this.reason = reason;
        this.method = method;
        this.path = path;
    }

    private static String describe(int status, String errorType, String reason, String method, String path) {
        var sb = new StringBuilder(method).append(' ').append(path).append(": ");
        sb.append(status == 0 ? "I/O error" : "HTTP " + status);
        if (errorType != null) {
            sb.append(' ').append(errorType);
        }
        if (reason != null) {
            sb.append(": ").append(reason);
        }
        return sb.toString();
    }

    public int status() {
        return status;
    }

    public String errorType() {
        return errorType;
    }

    public String reason() {
        return reason;
    }

    public String method() {
        return method;
    }

    public String path() {
        return path;
    }

    public boolean isNotFound() {
        return status == 404;
    }

    public boolean isConflict() {
        return status == 409 || "resource_already_exists_exception".equals(errorType);
    }
}
