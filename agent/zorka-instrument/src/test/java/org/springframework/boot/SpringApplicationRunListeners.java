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

import org.springframework.context.ConfigurableApplicationContext;

import java.time.Duration;

/** Fake of Boot's run listeners: package private, as in Boot, with one listener that {@code ready} calls. */
class SpringApplicationRunListeners {

    private final Runnable readyListener;

    SpringApplicationRunListeners(Runnable readyListener) {
        this.readyListener = readyListener;
    }

    void starting(Object bootstrapContext, Class<?> mainApplicationClass) {
    }

    void started(ConfigurableApplicationContext context, Duration timeTaken) {
    }

    /** As Boot 4 does it: called also for a context that no longer runs, and no listener is told then. */
    void ready(ConfigurableApplicationContext context, Duration timeTaken) {
        if (context.isRunning() && readyListener != null) {
            readyListener.run();
        }
    }

    void failed(ConfigurableApplicationContext context, Throwable exception) {
    }
}
