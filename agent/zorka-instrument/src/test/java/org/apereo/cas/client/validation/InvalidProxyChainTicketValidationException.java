package org.apereo.cas.client.validation;

/** Fake of a refused proxy ticket. */
public class InvalidProxyChainTicketValidationException extends TicketValidationException {

    public InvalidProxyChainTicketValidationException(String message) {
        super(message);
    }
}
