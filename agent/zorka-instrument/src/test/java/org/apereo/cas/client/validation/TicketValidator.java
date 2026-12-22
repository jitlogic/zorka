package org.apereo.cas.client.validation;

/** Fake of the CAS client's ticket validator. */
public interface TicketValidator {

    Object validate(String ticket, String service) throws TicketValidationException;
}
