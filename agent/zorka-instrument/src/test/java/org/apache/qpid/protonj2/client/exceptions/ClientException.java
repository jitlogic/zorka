package org.apache.qpid.protonj2.client.exceptions;

/** Fake of {@code ClientException} (checked, as in ProtonJ2). */
public class ClientException extends Exception {
    public ClientException(String message) {
        super(message);
    }
}
