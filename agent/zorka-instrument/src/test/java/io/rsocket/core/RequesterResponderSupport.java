package io.rsocket.core;

import io.rsocket.DuplexConnection;
import io.rsocket.Payload;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Fake of rsocket-core's {@code RequesterResponderSupport}: the streams of a connection and the frames it sent. */
public class RequesterResponderSupport implements DuplexConnection {

    private final Map<Integer, Object> streams = new HashMap<Integer, Object>();
    private final List<String> frames = Collections.synchronizedList(new ArrayList<String>());
    private final List<byte[]> metadata = Collections.synchronizedList(new ArrayList<byte[]>());
    private int nextId = 1;
    /** Payload frames longer than this (data bytes) are refused before anything is sent. */
    int maxFrameLength = Integer.MAX_VALUE;
    private volatile boolean failSends;

    synchronized int addAndGetNextStreamId(Object handler) {
        int id = nextId;
        nextId += 2;
        streams.put(id, handler);
        return id;
    }

    synchronized int getNextStreamId() {
        int id = nextId;
        nextId += 2;
        return id;
    }

    synchronized boolean add(int streamId, Object handler) {
        streams.put(streamId, handler);
        return true;
    }

    synchronized void remove(int streamId, Object handler) {
        streams.remove(streamId);
    }

    synchronized Object get(int streamId) {
        return streams.get(streamId);
    }

    /** Sends a frame with a payload and releases the payload ({@code sendReleasingPayload}). */
    void send(int streamId, String type, Payload p) {
        byte[] md = null;
        if (p.hasMetadata()) {
            java.nio.ByteBuffer b = p.getMetadata();
            md = new byte[b.remaining()];
            b.get(md);
        }
        frames.add(type + " " + streamId + " " + p.getDataUtf8());
        metadata.add(md);
        p.release();
    }

    /** {@code DuplexConnection}: a request frame from {@code SendUtils}; the caller releases the payload. */
    @Override
    public void sendPayload(int streamId, String type, Payload p) {
        if (failSends) {
            throw new IllegalStateException("send failed");
        }
        byte[] md = null;
        if (p.hasMetadata()) {
            java.nio.ByteBuffer b = p.getMetadata();
            md = new byte[b.remaining()];
            b.get(md);
        }
        frames.add(type + " " + streamId + " " + p.getDataUtf8());
        metadata.add(md);
    }

    /** Frames whose data is longer than {@code n} bytes are refused as too big. */
    public void maxFrameLength(int n) {
        maxFrameLength = n;
    }

    /** Every later payload frame fails to be sent. */
    public void failSends() {
        failSends = true;
    }

    void sendFrame(int streamId, String type) {
        frames.add(type + " " + streamId);
    }

    /** @return the frames sent, as {@code "<type> <stream id>[ <data>]"} */
    public List<String> frames() {
        return new ArrayList<String>(frames);
    }

    /** @return the metadata of the payload frames sent, in order (null for a payload without metadata) */
    public List<byte[]> metadataSent() {
        return new ArrayList<byte[]>(metadata);
    }
}
