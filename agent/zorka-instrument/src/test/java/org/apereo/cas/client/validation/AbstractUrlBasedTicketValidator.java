package org.apereo.cas.client.validation;

/** Fake of the validators that ask the CAS server: the parts of their URL are protected, {@code validate} is final. */
public abstract class AbstractUrlBasedTicketValidator implements TicketValidator {

    private final String casServerUrlPrefix;

    protected AbstractUrlBasedTicketValidator(String casServerUrlPrefix) {
        this.casServerUrlPrefix = casServerUrlPrefix;
    }

    protected abstract String getUrlSuffix();

    protected abstract Object retrieveResponseFromServer(String validationUrl, String ticket)
        throws TicketValidationException;

    protected final String getCasServerUrlPrefix() {
        return casServerUrlPrefix;
    }

    @Override
    public final Object validate(String ticket, String service) throws TicketValidationException {
        return retrieveResponseFromServer(casServerUrlPrefix + "/" + getUrlSuffix() + "?ticket=" + ticket
            + "&service=" + service, ticket);
    }
}
