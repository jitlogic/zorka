package com.example.webflux;

/** Like an exception annotated {@code @ResponseStatus(NOT_FOUND)}: no {@code getStatusCode()}; handlers answer 404. */
public class NotFoundException extends RuntimeException {

    public NotFoundException() {
        super("not found");
    }
}
