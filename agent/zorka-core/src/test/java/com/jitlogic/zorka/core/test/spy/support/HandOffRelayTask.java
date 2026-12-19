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

import java.util.concurrent.Executor;

/**
 * A task that hands work off again: {@code run()} is a receiving method (a Probe resumes the context there) and
 * {@code relay()} is a submit point (a Probe hands the next task off there), so the next task is resumed from a
 * resumed Span.
 */
public class HandOffRelayTask implements Runnable {

    private final Executor executor;
    private final Runnable next;

    public HandOffRelayTask(Executor executor, Runnable next) {
        this.executor = executor;
        this.next = next;
    }

    @Override
    public void run() {
        relay(executor, next);
    }

    public void relay(Executor executor, Runnable task) {
        executor.execute(task);
    }
}
