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

package com.jitlogic.zorka.core.mod;

import com.jitlogic.zorka.api.TaskHandle;
import com.jitlogic.zorka.core.util.TaskScheduler;

import java.util.concurrent.ScheduledFuture;

/**
 * {@link TaskHandle} of a task scheduled by a Module on the agent's {@link TaskScheduler}.
 */
public class ScheduledTask implements TaskHandle, AutoCloseable {

    private final ScheduledFuture<?> future;

    private ScheduledTask(ScheduledFuture<?> future) {
        this.future = future;
    }

    /**
     * Schedules a task at a fixed rate on {@link TaskScheduler#instance()}.
     */
    public static ScheduledTask schedule(Runnable task, long intervalMillis, long delayMillis) {
        return new ScheduledTask(TaskScheduler.instance().schedule(task, intervalMillis, delayMillis));
    }

    @Override
    public void cancel() {
        future.cancel(false);
    }

    @Override
    public boolean isCancelled() {
        return future.isCancelled();
    }

    /** Cancels the task (stop action of its Module). */
    @Override
    public void close() {
        cancel();
    }
}
