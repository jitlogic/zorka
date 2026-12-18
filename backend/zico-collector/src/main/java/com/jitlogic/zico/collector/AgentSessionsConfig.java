package com.jitlogic.zico.collector;

import java.time.Duration;
import java.util.Objects;

/** @param sessionTimeout an Agent Session idle longer than this is expired */
public record AgentSessionsConfig(Duration sessionTimeout) {

    public AgentSessionsConfig {
        Objects.requireNonNull(sessionTimeout, "sessionTimeout");
        if (sessionTimeout.isNegative() || sessionTimeout.isZero()) {
            throw new IllegalArgumentException("sessionTimeout must be positive: " + sessionTimeout);
        }
    }
}
