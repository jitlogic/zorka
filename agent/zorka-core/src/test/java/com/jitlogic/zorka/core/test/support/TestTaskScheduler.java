/*
 * Copyright (c) 2012-2020 Rafał Lewczuk All Rights Reserved.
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

package com.jitlogic.zorka.core.test.support;

import com.jitlogic.zorka.core.Labeled;
import com.jitlogic.zorka.core.util.TaskScheduler;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Delayed;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public class TestTaskScheduler extends TaskScheduler {

    public static TestTaskScheduler instance() {
        instance = new TestTaskScheduler();
        return (TestTaskScheduler)instance;
    }

    private List<Runnable> scheduled = new ArrayList<Runnable>();
    private List<Long> intervals = new ArrayList<Long>();
    private List<Runnable> single = new ArrayList<Runnable>();

    /** Like the real scheduler: a period of zero or less is refused. */
    public ScheduledFuture<?> schedule(Runnable runnable, long interval, long delay) {
        if (interval <= 0) {
            throw new IllegalArgumentException("interval: " + interval);
        }
        scheduled.add(runnable);
        intervals.add(interval);
        return new TestFuture(runnable);
    }

    /** Keeps the task until {@link #runSingle()}; {@link #getScheduled()} and {@link #runCycle} do not see it. */
    @Override
    public void scheduleOnce(Runnable runnable) {
        single.add(runnable);
    }

    /** Takes the tasks scheduled for a single run and runs them. @return their number */
    public int runSingle() {
        List<Runnable> tasks = single;
        single = new ArrayList<Runnable>();
        for (Runnable r : tasks) {
            r.run();
        }
        return tasks.size();
    }

    /** Scheduled tasks, in scheduling order (cancelled ones removed). */
    public List<Runnable> getScheduled() {
        return scheduled;
    }

    /** Intervals (ms) of every schedule() call, in order (cancelled ones kept). */
    public List<Long> getIntervals() {
        return intervals;
    }

    /** Future of a test task: cancelling it removes the task from the scheduled list. */
    private class TestFuture implements ScheduledFuture<Object> {
        private final Runnable runnable;
        private volatile boolean cancelled;

        TestFuture(Runnable runnable) {
            this.runnable = runnable;
        }

        @Override
        public long getDelay(TimeUnit unit) {
            return 0;
        }

        @Override
        public int compareTo(Delayed o) {
            return 0;
        }

        @Override
        public boolean cancel(boolean mayInterruptIfRunning) {
            if (cancelled) {
                return false;
            }
            cancelled = true;
            scheduled.remove(runnable);
            return true;
        }

        @Override
        public boolean isCancelled() {
            return cancelled;
        }

        @Override
        public boolean isDone() {
            return cancelled;
        }

        @Override
        public Object get() {
            return null;
        }

        @Override
        public Object get(long timeout, TimeUnit unit) {
            return null;
        }
    }

    /**
     * Runs selected runnables.
     * @param filter either class name or class name and label split with ':'
     */
    public void runCycle(String filter) {
        String[] segs = filter.split(":");
        String className = segs[0], label = segs.length > 1 ? segs[1] : null;

        for (Runnable r : scheduled) {
            if (!"*".equals(className) && !r.getClass().getName().equals(className)) {
                continue;
            }
            if (label != null && !(r instanceof Labeled && label.equals(((Labeled)r).getLabel()))) {
                continue;
            }
            r.run();
        }
    }

}
