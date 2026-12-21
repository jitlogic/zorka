package org.apache.kafka.common.header.internals;

import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.Headers;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** As kafka-clients: {@code KafkaProducer.doSend} makes the headers of a sent record read-only. */
public class RecordHeaders implements Headers {

    private final List<Header> headers = new ArrayList<Header>();
    private volatile boolean isReadOnly;

    /** Write attempts, failed ones included (for the tests). */
    public int writes;

    @Override
    public Headers add(Header header) throws IllegalStateException {
        writes++;
        canWrite();
        headers.add(header);
        return this;
    }

    @Override
    public Headers add(String key, byte[] value) throws IllegalStateException {
        return add(new RecordHeader(key, value));
    }

    @Override
    public Header lastHeader(String key) {
        for (int i = headers.size() - 1; i >= 0; i--) {
            if (headers.get(i).key().equals(key)) {
                return headers.get(i);
            }
        }
        return null;
    }

    @Override
    public Header[] toArray() {
        return headers.toArray(new Header[0]);
    }

    @Override
    public Iterator<Header> iterator() {
        return headers.iterator();
    }

    public void setReadOnly() {
        this.isReadOnly = true;
    }

    private void canWrite() {
        if (isReadOnly) {
            throw new IllegalStateException("RecordHeaders has been closed.");
        }
    }

    /** The values of a header as UTF-8 strings (for the tests). */
    public List<String> all(String key) {
        List<String> ret = new ArrayList<String>();
        for (Header h : headers) {
            if (h.key().equals(key)) {
                ret.add(h.value() != null ? new String(h.value(), StandardCharsets.UTF_8) : null);
            }
        }
        return ret;
    }
}
