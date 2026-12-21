package org.apache.kafka.common.header;

public interface Headers extends Iterable<Header> {

    Headers add(Header header) throws IllegalStateException;

    Headers add(String key, byte[] value) throws IllegalStateException;

    Header lastHeader(String key);

    Header[] toArray();
}
