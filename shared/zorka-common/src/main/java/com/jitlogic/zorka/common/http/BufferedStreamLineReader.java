package com.jitlogic.zorka.common.http;

import com.jitlogic.zorka.common.util.ZorkaUtil;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Implemented from scratch because Java's BufferedReader is FUBAR'd when it comes to CR/LF/CRLF
 * handling. Shittiness of various parts of Java APIs is sometimes screamingly obvious.
 */
public class BufferedStreamLineReader {

    private int maxLine;
    private byte[] buf;
    private InputStream is;
    private boolean ended;

    public BufferedStreamLineReader(InputStream is, int maxLine) {
        this.is = is;
        this.maxLine = maxLine;
        buf = new byte[128];
    }

    /**
     * Reads a line, without its CR LF. At the end of the stream it returns what is left of it, which may be an empty
     * string: {@link #isEnded()} tells that from a line.
     */
    public String readLine() {
        try {
            int pos = 0;
            for (int ch = is.read(); ch >= 0; ch = is.read()) {
                if (ch == '\n') {
                    ended = false;
                    return new String(ZorkaUtil.clipArray(buf, pos));
                } else if (ch != '\r') {
                    if (pos >= maxLine) {
                        throw new HttpException("Error decoding HTTP message", 400, HttpDecoder.TOO_LARGE_MSG, null, null);
                    }
                    if (pos >= buf.length) buf = ZorkaUtil.clipArray(buf, Math.min(buf.length + 128, maxLine));
                    buf[pos] = (byte)ch;
                    pos++;
                }
            }
            ended = true;
            return new String(ZorkaUtil.clipArray(buf, pos));
        } catch (IOException e) {
            throw new HttpException("I/O error reading", 503, "", null, e);
        }
    }

    /** Tells whether the last line read ended with the stream, not with a line feed. */
    public boolean isEnded() {
        return ended;
    }

    /**
     * Reads exactly <code>len</code> bytes.
     *
     * @throws HttpException if the stream ends before that
     */
    public byte[] readData(int len) {
        int pos = 0;
        byte[] buf = new byte[len];

        try {
            for (int r = is.read(buf); r >= 0 && pos < len; r = is.read(buf, pos, len - pos)) {
                pos += r;
            }
        } catch (IOException e) {
            throw new HttpException("I/O error reading", 503, "", null, e);
        }

        if (pos < len) {
            throw new HttpException("Error decoding HTTP message", 400, HttpDecoder.MALFORMED_MSG, null, null);
        }

        return buf;
    }

    /**
     * Reads all bytes up to the end of the stream.
     *
     * @throws HttpException if there are more than <code>max</code> of them
     */
    public byte[] readToEnd(int max) {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];

        try {
            for (int n = is.read(chunk); n >= 0; n = is.read(chunk)) {
                // Not data.size() + n > max: that overflows for a limit near Integer.MAX_VALUE.
                if (n > max - data.size()) {
                    throw new HttpException("Error decoding HTTP message", 400, HttpDecoder.TOO_LARGE_MSG, null, null);
                }
                data.write(chunk, 0, n);
            }
        } catch (IOException e) {
            throw new HttpException("I/O error reading", 503, "", null, e);
        }

        return data.toByteArray();
    }

}
