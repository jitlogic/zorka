package org.apereo.cas.client.validation;

/** Fake of a refused ticket. */
public class TicketValidationException extends Exception {

    public TicketValidationException(String message) {
        super(message);
    }
}
