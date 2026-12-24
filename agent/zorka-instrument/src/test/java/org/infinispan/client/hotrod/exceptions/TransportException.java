package org.infinispan.client.hotrod.exceptions;

/** Fake of what a sync call throws for a transport failure: its message repeats the cause's. */
public class TransportException extends RuntimeException {

    public TransportException(Throwable cause) {
        super(cause.toString(), cause);
    }
}
