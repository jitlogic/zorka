package org.apache.kafka.common.header.internals;

import org.apache.kafka.common.header.Header;

public class RecordHeader implements Header {

    private final String key;
    private final byte[] value;

    public RecordHeader(String key, byte[] value) {
        this.key = key;
        this.value = value;
    }

    @Override
    public String key() {
        return key;
    }

    @Override
    public byte[] value() {
        return value;
    }
}
