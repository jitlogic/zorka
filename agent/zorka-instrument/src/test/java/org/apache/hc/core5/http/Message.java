package org.apache.hc.core5.http;

/** Test stub under httpcore 5's name ({@code final} there): a head and a body. */
public final class Message {
    private final Object head;

    public Message(Object head) {
        this.head = head;
    }

    public Object getHead() {
        return head;
    }
}
