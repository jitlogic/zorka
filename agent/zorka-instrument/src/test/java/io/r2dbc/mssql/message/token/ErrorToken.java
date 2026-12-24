package io.r2dbc.mssql.message.token;

import io.r2dbc.mssql.message.Message;

/** Fake of an error of the server. */
public final class ErrorToken implements Message {
    private final long number;

    public ErrorToken(long number) {
        this.number = number;
    }

    public long getNumber() {
        return number;
    }
}
