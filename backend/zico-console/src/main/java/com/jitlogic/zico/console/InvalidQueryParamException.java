package com.jitlogic.zico.console;

/** A query or path parameter with an invalid value; the message is {@code "<param>: <problem>"}. */
public class InvalidQueryParamException extends RuntimeException {

    private final String param;

    public InvalidQueryParamException(String param, String message) {
        super(param + ": " + message);
        this.param = param;
    }

    /** Name of the offending parameter. */
    public String param() {
        return param;
    }
}
