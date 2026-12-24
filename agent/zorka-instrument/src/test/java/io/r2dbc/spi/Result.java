package io.r2dbc.spi;

import org.reactivestreams.Publisher;

/** Fake of the R2DBC SPI. */
public interface Result {
    /** The rows; an error of the server becomes an exception here. */
    Publisher<Object> map();

    /** The segments, errors among them; the application asks an error segment for its exception. */
    Publisher<Object> flatMap();
}
