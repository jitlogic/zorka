package io.r2dbc.postgresql.api;

import io.r2dbc.postgresql.message.backend.ErrorResponse;

/** Fake of the driver's error details. */
public final class ErrorDetails {
    private final String code;

    public ErrorDetails(ErrorResponse response) {
        this.code = response.getFields().get(1).getValue();
    }

    public String getCode() {
        return code;
    }
}
