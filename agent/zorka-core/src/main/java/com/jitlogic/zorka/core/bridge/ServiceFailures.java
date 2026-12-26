/*
 * Copyright 2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.jitlogic.zorka.core.bridge;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.util.ThrowableUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Failures of one service of the Bridge between the Embedded Agent and its application (Agent design § 3, "Failures").
 * A service of the Agent has one object for the life of the JVM, each registration and each subscription one of its own:
 * all failures are counted, the first one of each object is logged.
 */
public final class ServiceFailures {

    private static final Logger log = LoggerFactory.getLogger(ServiceFailures.class);

    private final String service;
    private final AtomicBoolean warned = new AtomicBoolean();
    private volatile boolean closed;

    /** @param service name of the service, for the message */
    public ServiceFailures(String service) {
        this.service = service;
    }

    /**
     * Counts a failure, and logs the first one. Never throws and does not keep the exception: its class may be the
     * application's, and so may the code that reads its message.
     */
    public void failed(Throwable e) {
        if (closed) {
            return;
        }
        try {
            AgentDiagnostics.inc(AgentDiagnostics.BRIDGE_ERRORS);
            if (warned.compareAndSet(false, true)) {
                log.warn("The service " + service + " failed: " + ThrowableUtil.text(e)
                        + ". Further failures are only counted (BridgeErrors).", e);
            }
        } catch (Throwable ignored) {
            // a log that cannot take this one must not reach the caller either
        }
    }

    /** The registration has ended: a call that is still running may fail without a message and without being counted. */
    public void close() {
        closed = true;
    }

    public boolean isClosed() {
        return closed;
    }
}
