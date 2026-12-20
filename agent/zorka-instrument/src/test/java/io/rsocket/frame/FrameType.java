package io.rsocket.frame;

/** Fake of rsocket-core's {@code FrameType}: the request frames the fakes send. */
public enum FrameType {
    REQUEST_RESPONSE, REQUEST_FNF, REQUEST_STREAM
}
