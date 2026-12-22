package org.springframework.security.kerberos.authentication;

/** Fake of the Kerberos ticket validator. */
public interface KerberosTicketValidator {

    Object validateTicket(byte[] token);
}
