package com.jitlogic.zico.app.api;

/** The configured Store has no segments to rotate (409). */
class RotateUnsupportedException extends RuntimeException {

    RotateUnsupportedException(UnsupportedOperationException cause) {
        super("the configured Store does not support rotate", cause);
    }
}
