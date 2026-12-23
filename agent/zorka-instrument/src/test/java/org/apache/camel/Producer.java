package org.apache.camel;

/** Fake of the producer interface ({@code getEndpoint} comes from {@code EndpointAware} in Camel). */
public interface Producer extends Processor {
    Endpoint getEndpoint();
}
