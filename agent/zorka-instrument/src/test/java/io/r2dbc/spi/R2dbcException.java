package io.r2dbc.spi;

/** Fake of the R2DBC SPI. */
public class R2dbcException extends RuntimeException {
    public R2dbcException(String reason) {
        super(reason);
    }
}
