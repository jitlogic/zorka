package com.jitlogic.zico.app.store;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

/** {@code zico.collector.*}: Agent Sessions and agent request limits. */
@ConfigurationProperties("zico.collector")
public class ZicoCollectorProperties {

    /** An Agent Session idle longer than this is dropped; the agent then resends its Symbols. */
    private Duration sessionTimeout = Duration.ofMinutes(15);

    /** Largest agent request body; larger ones get 202 and are counted as rejected (too-large). */
    private DataSize maxBodySize = DataSize.ofMegabytes(16);

    public Duration getSessionTimeout() {
        return sessionTimeout;
    }

    public void setSessionTimeout(Duration sessionTimeout) {
        this.sessionTimeout = sessionTimeout;
    }

    public DataSize getMaxBodySize() {
        return maxBodySize;
    }

    public void setMaxBodySize(DataSize maxBodySize) {
        this.maxBodySize = maxBodySize;
    }
}
