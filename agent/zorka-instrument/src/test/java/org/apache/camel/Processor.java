package org.apache.camel;

public interface Processor {
    void process(Exchange exchange) throws Exception;
}
