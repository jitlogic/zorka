package com.example.webflux;

/**
 * Like Spring's {@code WebClientResponseException}: {@code getStatusCode()} is the downstream status, but no handler
 * maps it, so Boot's error handler answers 500.
 */
public class DownstreamException extends RuntimeException {

    private final StatusException.Code code;

    public DownstreamException(int code) {
        super("downstream " + code);
        this.code = new StatusException.Code(code);
    }

    public StatusException.Code getStatusCode() {
        return code;
    }
}
