package com.jitlogic.zico.app.api;

/** The requested Trace or Span is not in the Store (404). */
class NotFoundException extends RuntimeException {

    NotFoundException(String message) {
        super(message);
    }
}
