package org.springframework.web.socket;

/** Test stub under Spring's name. */
public final class CloseStatus {

    public static final CloseStatus NORMAL = new CloseStatus(1000);
    public static final CloseStatus SERVER_ERROR = new CloseStatus(1011);

    private final int code;

    public CloseStatus(int code) {
        this.code = code;
    }

    public int getCode() {
        return code;
    }

    @Override
    public String toString() {
        return "CloseStatus[" + code + "]";
    }
}
