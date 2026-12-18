package com.jitlogic.zico.app.store;

import com.jitlogic.zico.collector.AgentSessions;
import java.util.concurrent.TimeUnit;
import org.springframework.scheduling.annotation.Scheduled;

/** Sweeps expired Agent Sessions every 60 s, so that an idle zico still lowers its active Session count. */
class SessionExpiry {

    private final AgentSessions sessions;

    SessionExpiry(AgentSessions sessions) {
        this.sessions = sessions;
    }

    @Scheduled(fixedRate = 60, timeUnit = TimeUnit.SECONDS)
    void expire() {
        sessions.expire();
    }
}
