package io.r2dbc.spi;

/** Fake of the R2DBC SPI. */
public class R2dbcBadGrammarException extends R2dbcException {
    public R2dbcBadGrammarException(String reason) {
        super(reason);
    }
}
