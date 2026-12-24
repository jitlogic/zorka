/*
 * Copyright 2012-2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package org.springframework.boot;

import java.time.Duration;
import java.util.function.BooleanSupplier;

/** Calls the package private run listeners, as {@code SpringApplication} does. */
public final class RunListenersDriver {

    private RunListenersDriver() {
    }

    public static Object listeners(Runnable readyListener) {
        return new SpringApplicationRunListeners(readyListener);
    }

    public static void starting(Object listeners) {
        ((SpringApplicationRunListeners) listeners).starting(null, RunListenersDriver.class);
    }

    public static void started(Object listeners, Duration timeTaken) {
        ((SpringApplicationRunListeners) listeners).started(null, timeTaken);
    }

    /** @param running false for a context that was closed during the run, as by an {@code ApplicationRunner} */
    public static void ready(Object listeners, Duration timeTaken, boolean running) {
        ready(listeners, timeTaken, () -> running);
    }

    /** @param running asked by the context each time it is asked whether it runs, as Boot's context is */
    public static void ready(Object listeners, Duration timeTaken, BooleanSupplier running) {
        ((SpringApplicationRunListeners) listeners).ready(() -> running.getAsBoolean(), timeTaken);
    }

    public static void failed(Object listeners) {
        ((SpringApplicationRunListeners) listeners).failed(null, new IllegalStateException("failed run"));
    }
}
