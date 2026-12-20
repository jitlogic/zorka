package io.rsocket.exceptions;

/** Fake of rsocket-core's {@code ApplicationErrorException}: an ERROR frame from the responder. */
public class ApplicationErrorException extends RuntimeException {
    public ApplicationErrorException(String message) {
        super(message);
    }
}
