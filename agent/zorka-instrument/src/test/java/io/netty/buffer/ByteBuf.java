package io.netty.buffer;

/**
 * Fake of Netty's {@code ByteBuf} as an RSocket frame: the frame's type, its payload (already decoded) and whether
 * fragments follow. Only the type matters to the hooks ({@code handleRequestResponse(int, ByteBuf)} and others).
 */
public class ByteBuf {
    private final String type;
    private final Object payload;
    private final boolean follows;

    public ByteBuf(String type, Object payload, boolean follows) {
        this.type = type;
        this.payload = payload;
        this.follows = follows;
    }

    public String type() {
        return type;
    }

    public Object payload() {
        return payload;
    }

    public boolean hasFollows() {
        return follows;
    }
}
