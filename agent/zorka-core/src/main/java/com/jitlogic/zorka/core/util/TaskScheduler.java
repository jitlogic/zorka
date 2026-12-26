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
package com.jitlogic.zorka.core.util;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Trivial singleton wrapper around ScheduledExcutorService.
 *
 * <p>Its thread has a null context class loader, not that of whoever scheduled the first task: libraries whose objects
 * are read there (gauge getters) then fall back to their own loader, where the system class loader cannot see the
 * classes and resources of a fat jar.</p>
 *
 * @author rafal.lewczuk@jitlogic.com
 */
public class TaskScheduler {

    /** Scheduler instance. */
    protected static TaskScheduler instance = new TaskScheduler();

    /** Returns task scheduler instance. */
    public static TaskScheduler instance() {
        return instance;
    }

    /** Executor */
    private ScheduledExecutorService executor;

    /** Hidden constructor. Use instance() method to get scheduler instance. */
    protected TaskScheduler() {
        executor = Executors.newSingleThreadScheduledExecutor(new DaemonThreadFactory("ZORKA-scheduler") {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = super.newThread(r);
                t.setContextClassLoader(null);
                return t;
            }
        });
    }

    /**
     * Schedules task to be run at fixed intervals.
     *
     * @param runnable runnable task
     *
     * @param interval interval
     * @param delay
     *
     * @return future of the scheduled task (cancel it to stop the task)
     */
    public ScheduledFuture<?> schedule(Runnable runnable, long interval, long delay) {
        return executor.scheduleAtFixedRate(runnable, delay, interval, TimeUnit.MILLISECONDS);
    }

    /** Runs a task once on the scheduler's thread, as soon as that is free. */
    public void scheduleOnce(Runnable runnable) {
        executor.execute(runnable);
    }
}
