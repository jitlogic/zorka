package org.apache.qpid.protonj2.client.transport;

/** Fake of {@code org.apache.qpid.protonj2.client.transport.Transport}: the connection's peer. */
public interface Transport {
    String getHost();

    int getPort();
}
