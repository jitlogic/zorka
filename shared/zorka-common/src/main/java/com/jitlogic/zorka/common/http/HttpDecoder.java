/* Derived from httpkit (http://http-kit.org) under Apache License. See LICENSE.txt for more details.  */

package com.jitlogic.zorka.common.http;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static com.jitlogic.zorka.common.http.HttpProtocol.*;

public class HttpDecoder {

    private Logger log = LoggerFactory.getLogger(HttpDecoder.class);

    public final static String MALFORMED_MSG = "malformed HTTP message";
    public final static String TOO_LARGE_MSG = "too large";

    public static final int BODY_MAX = 8 * 1024 * 1024;
    public static final int LINE_MAX = 32 * 1024;

    /** A chunk size and a Content-Length: digits only, no sign (which Integer.parseInt would take). */
    private static final Pattern RE_CHUNK_SIZE = Pattern.compile(HEX + "+");
    private static final Pattern RE_CONTENT_LENGTH = Pattern.compile(DIGIT + "+");

    private final int maxBody;
    private final int maxLine;
    private final int maxHeaders;

    private HttpMessage httpMessage;

    private int contentLength = 0;
    boolean chunked = false;
    /** The body of the message being decoded is all that is left of the stream. */
    private boolean bodyToEnd = false;
    /** The message being decoded has no body: the answer to HEAD, or a 1xx, 204 or 304 response, whatever its headers say. */
    private boolean noBody = false;
    /** Bytes of the header and trailer lines of the message being decoded, their CR LF included. */
    private int fieldsSize = 0;

    private HttpConfig config;
    private BufferedStreamLineReader reader;

    public HttpDecoder(InputStream is, HttpConfig config) {
        this.reader = new BufferedStreamLineReader(is, config.getMaxLineSize());
        this.config = config;
        this.maxLine = config.getMaxLineSize();
        this.maxBody = config.getMaxBodySize();
        this.maxHeaders = config.getMaxHeadersSize();
    }

    private void parseResponseLine(HttpMethod requestMethod) {
        String line = reader.readLine();
        if (log.isDebugEnabled()) log.debug("RES: " + line);
        Matcher m = RE_RESP_LINE.matcher(line);
        if (m.matches()) {
            httpMessage.setVersion(m.group(1));
            httpMessage.setStatus(Integer.parseInt(m.group(2)));
            httpMessage.setStatusLine(m.group(3));
            // The answer to HEAD carries the headers of the GET, not its body (RFC 9110, 9.3.2).
            noBody = requestMethod == HttpMethod.HEAD || emptyBodyExpected(httpMessage.getStatus());
        } else {
            throw new HttpException("Error decoding HTTP message", 400, MALFORMED_MSG, line, null);
        }
    }

    private void parseRequestLine() {
        String line = reader.readLine();
        if (log.isDebugEnabled()) log.debug("REQ: " + line);
        if (line.isEmpty()) throw new HttpClosedException();
        Matcher m = RE_REQ_LINE.matcher(line);
        if (m.matches()) {
            httpMessage.setMethod(HttpMethod.valueOf(m.group(1)));
            httpMessage.setUri(m.group(2));
            httpMessage.setQuery(m.group(3));
            httpMessage.setVersion(m.group(4));
        } else {
            throw new HttpException("Error decoding HTTP message", 400, MALFORMED_MSG, line, null);
        }
    }

    private void processHeader(String k, String v) {
        if (v.indexOf(',') != -1) {
            for (String s : v.split(",")) {
                httpMessage.header(k, s);
            }
        } else {
            httpMessage.header(k, v);
        }
    }

    private int processContentLength(String cl) {
        int rr = 0;
        if (cl != null) {
            if (!RE_CONTENT_LENGTH.matcher(cl).matches()) {
                throw new HttpException("Error decoding HTTP message", 400, MALFORMED_MSG, "Content-Length: " + cl, null);
            }
            try {
                rr = Integer.parseInt(cl);
                if (rr > maxBody) {
                    throw new HttpException("Error decoding HTTP message", 400, TOO_LARGE_MSG, cl, null);
                }
            } catch (NumberFormatException e) {
                throw new HttpException("Error decoding HTTP message", 400, MALFORMED_MSG, "Content-Length: " + cl, e);
            }
        }
        return rr;
    }

    /** Counts a header or trailer line against the limit on the headers. */
    private void countField(String line) {
        fieldsSize += line.length() + 2; // with its CR LF
        if (fieldsSize > maxHeaders) {
            throw new HttpException("Error decoding HTTP message", 400, TOO_LARGE_MSG, null, null);
        }
        if (log.isDebugEnabled()) log.debug("HDR: " + line);
    }

    private void parseHeaders() {
        String line = reader.readLine();
        String cl = null;

        while (line != null && !line.isEmpty()) {
            countField(line);
            Matcher m = RE_HEADER.matcher(line);
            if (!m.matches()) {
                throw new HttpException("Error parsing HTTP header", 400, MALFORMED_MSG, line, null);
            }
            String k = m.group(1), v = m.group(2).trim(); // the pattern leaves the trailing whitespace in
            processHeader(k, v);
            if (H_TRANSFER_ENCODING.equalsIgnoreCase(k)) {
                chunked |= processTransferEncoding(v);
            }
            if (H_CONTENT_LENGTH.equalsIgnoreCase(k)) {
                // Two lengths leave the end of the message unknown (RFC 9112, 6.3).
                if (cl != null && !cl.equals(v)) {
                    throw new HttpException("Error decoding HTTP message", 400, MALFORMED_MSG, "Content-Length: " + v, null);
                }
                cl = v;
            }
            line = reader.readLine();
        }
        // The headers end with a blank line: without it the message was cut short.
        if (reader.isEnded()) {
            throw new HttpException("Error decoding HTTP message", 400, MALFORMED_MSG, null, null);
        }
        // A response without a body may name the size of the full document (RFC 9110, 8.6).
        this.contentLength = chunked || noBody ? 0 : processContentLength(cl);
        // A response that names no length ends with the connection; a request without one has no body (RFC 9112, 6.3).
        // A Transfer-Encoding that names no coding (empty, or only commas) counts as none: only chunked is a coding here.
        this.bodyToEnd = httpMessage.isResponse() && !noBody && cl == null && !chunked;
    }

    /**
     * Checks the codings of one Transfer-Encoding line. Only chunked is decoded: any other coding, alone or in a list,
     * refuses the message, unless it has no body. Empty list elements are skipped (RFC 9110, 5.6.1).
     *
     * @return true if the line names chunked
     */
    private boolean processTransferEncoding(String v) {
        boolean named = false;
        for (String coding : v.split(",")) {
            String c = coding.trim();
            if ("chunked".equalsIgnoreCase(c)) {
                named = true;
            } else if (!c.isEmpty() && !noBody) {
                throw new HttpException("Error decoding HTTP message", 400, MALFORMED_MSG, "Transfer-Encoding: " + v, null);
            }
        }
        return named;
    }

    /**
     * Reads the trailer section after the last chunk, up to and including its blank line or to the end of the stream,
     * so that the next message of the connection starts where the stream is. The lines are counted and dropped, not
     * parsed: a field with an empty value is legal.
     */
    private void readTrailer() {
        for (String line = reader.readLine(); !line.isEmpty(); line = reader.readLine()) {
            countField(line);
        }
    }

    /**
     * Decodes a request, or a response whose request method is not known.
     *
     * @param isResponse true for a response
     */
    public HttpMessage decode(boolean isResponse) {
        return decodeMessage(isResponse, null);
    }

    /**
     * Decodes the response to a request.
     *
     * @param requestMethod the method of the request answered, null if unknown; the answer to HEAD has no body
     */
    public HttpMessage decodeResponse(HttpMethod requestMethod) {
        return decodeMessage(true, requestMethod);
    }

    private HttpMessage decodeMessage(boolean isResponse, HttpMethod requestMethod) {
        chunked = false;
        contentLength = 0;
        bodyToEnd = false;
        noBody = false;
        fieldsSize = 0;
        httpMessage = new HttpMessage(isResponse);

        if (!isResponse) {
            parseRequestLine();
        } else {
            parseResponseLine(requestMethod);
        }

        parseHeaders();

        if (noBody) {
            return httpMessage;
        }

        if (chunked) {
            // Collected in a growing buffer: the body may come in very many small chunks.
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            for (int rr = getChunkSize(reader.readLine()); rr > 0; rr = getChunkSize(reader.readLine())) {
                // Not readCount + rr > maxBody: that overflows for a huge chunk size.
                if (rr > maxBody - body.size()) {
                    throw new HttpException("Error decoding HTTP message", 400, TOO_LARGE_MSG, null, null);
                }
                body.write(reader.readData(rr), 0, rr);
                if (!reader.readLine().isEmpty()) { // the CR LF after the data
                    throw new HttpException("Error decoding HTTP message", 400, MALFORMED_MSG, null, null);
                }
            }
            readTrailer();
            if (body.size() > 0) httpMessage.setBody(body.toByteArray());
        } else if (contentLength > 0) {
            httpMessage.setBody(reader.readData(contentLength));
        } else if (bodyToEnd) {
            byte[] body = reader.readToEnd(maxBody);
            if (body.length > 0) httpMessage.setBody(body);
        }

        return httpMessage;
    }

    /**
     * Tells whether the body of the last decoded message ended with the stream: its connection cannot carry another
     * message.
     */
    public boolean isStreamEnded() {
        return bodyToEnd;
    }

    public void reset() {
        httpMessage = null;
    }

    private int getChunkSize(String hex) {
        hex = hex.trim();
        for (int i = 0; i < hex.length(); i++) {
            char c = hex.charAt(i);
            if (c == ';' || Character.isWhitespace(c) || Character.isISOControl(c)) {
                hex = hex.substring(0, i);
                break;
            }
        }
        if (!RE_CHUNK_SIZE.matcher(hex).matches()) {
            throw new HttpException("Error decoding HTTP message", 400, MALFORMED_MSG, hex, null);
        }
        try {
            return Integer.parseInt(hex, 16);
        } catch (NumberFormatException e) { // over Integer.MAX_VALUE
            throw new HttpException("Error decoding HTTP message", 400, MALFORMED_MSG, hex, e);
        }
    }
}
