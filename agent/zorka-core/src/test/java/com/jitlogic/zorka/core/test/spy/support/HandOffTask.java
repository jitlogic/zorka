/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.core.test.spy.support;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The task of the context hand-off tests: {@code run()} is the receiving method (a Probe resumes the context there)
 * and calls a nested method that sleeps, so the Call Tree of the resumed Span has a child.
 */
public class HandOffTask implements Runnable {

    private final CountDownLatch gate;
    private final long sleepMs;

    /** @param gate if not null, {@code run()} waits for it (10 s at most) before it does its work */
    public HandOffTask(CountDownLatch gate, long sleepMs) {
        this.gate = gate;
        this.sleepMs = sleepMs;
    }

    @Override
    public void run() {
        if (gate != null) {
            try {
                gate.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        nested();
    }

    /** Receiving method of the direct call form. */
    public void direct() {
        nested();
    }

    /** Receiving method whose Probe gives {@code resume} a Trace Type with a {@code ${...}} reference. */
    public void typed() {
        nested();
    }

    /** Receiving method whose Probe resumes with a queue wait attribute. */
    public void timed() {
        nested();
    }

    /** Receiving method whose Probe resumes with a queue wait attribute and only once per hand-off. */
    public void once() {
        nested();
    }

    public void nested() {
        try {
            Thread.sleep(sleepMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
