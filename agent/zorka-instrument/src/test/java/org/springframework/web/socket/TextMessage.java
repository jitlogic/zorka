package org.springframework.web.socket;

/** Test stub under Spring's name: a text message. */
public final class TextMessage implements WebSocketMessage<String> {

    private final String payload;

    public TextMessage(CharSequence payload) {
        this.payload = payload.toString();
    }

    @Override
    public String getPayload() {
        return payload;
    }

    @Override
    public String toString() {
        return "TextMessage[" + payload + "]";
    }
}
