package io.netty.handler.codec.http.websocketx;

/** Test stub under Netty's name: a frame with a text body. */
public abstract class WebSocketFrame {

    private final String text;

    protected WebSocketFrame(String text) {
        this.text = text;
    }

    public String text() {
        return text;
    }
}
