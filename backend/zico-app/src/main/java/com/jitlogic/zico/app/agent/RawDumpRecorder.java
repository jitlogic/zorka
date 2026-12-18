package com.jitlogic.zico.app.agent;

import com.jitlogic.zico.testkit.AgentProtocol;
import com.jitlogic.zico.testkit.RawDumpEntry;
import com.jitlogic.zico.testkit.RawDumpWriter;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Appends agent requests to the Raw Dump ({@code zico.dump.*}) through TESTKIT's {@link RawDumpWriter}. The file is
 * opened on the first write (so a disabled dump creates nothing) and reopened on the next write after a failure. A
 * failure never reaches the caller: it is logged at ERROR, at most once a minute.
 */
@Component
@EnableConfigurationProperties(ZicoDumpProperties.class)
class RawDumpRecorder {

    private static final Logger log = LoggerFactory.getLogger(RawDumpRecorder.class);

    /** Header names as in {@code traces1.txt}. */
    private static final String CONTENT_TYPE = "content-type";

    private final ZicoDumpProperties props;
    private final LogRateLimiter errors;
    private RawDumpWriter writer;

    RawDumpRecorder(ZicoDumpProperties props, Clock clock) {
        this.props = props;
        this.errors = new LogRateLimiter(clock);
    }

    /**
     * Records one request: {@code uri} ({@link AgentProtocol#SUBMIT_AGD} or {@link AgentProtocol#SUBMIT_TRC}), the
     * agent headers the request has, and the body.
     */
    void record(String uri, HttpServletRequest request, byte[] body) {
        if (!props.isEnabled()) {
            return;
        }
        Map<String, List<String>> headers = new LinkedHashMap<>();
        put(headers, CONTENT_TYPE, request, "Content-Type");
        put(headers, AgentProtocol.SESSION_ID, request, AgentProtocol.SESSION_ID);
        if (AgentProtocol.SUBMIT_AGD.equals(uri)) {
            put(headers, AgentProtocol.SESSION_RESET, request, AgentProtocol.SESSION_RESET);
        } else {
            put(headers, AgentProtocol.TRACE_ID, request, AgentProtocol.TRACE_ID);
        }
        write(new RawDumpEntry(uri, headers, body));
    }

    private synchronized void write(RawDumpEntry entry) {
        try {
            if (writer == null) {
                writer = new RawDumpWriter(props.getPath());
            }
            writer.write(entry);
        } catch (RuntimeException | IOException e) {
            closeQuietly();
            long suppressed = errors.tryLog();
            if (suppressed == LogRateLimiter.SUPPRESSED) {
                log.debug("Raw Dump write to {} failed", props.getPath(), e);
            } else {
                log.error("Raw Dump write to {} failed ({} more suppressed since the last one)", props.getPath(),
                        suppressed, e);
            }
        }
    }

    @PreDestroy
    synchronized void close() {
        closeQuietly();
    }

    private void closeQuietly() {
        if (writer != null) {
            try {
                writer.close();
            } catch (IOException e) {
                log.debug("closing Raw Dump {}", props.getPath(), e);
            }
            writer = null;
        }
    }

    private static void put(Map<String, List<String>> headers, String name, HttpServletRequest request,
            String header) {
        String value = request.getHeader(header);
        if (value != null) {
            headers.put(name, List.of(value));
        }
    }
}
