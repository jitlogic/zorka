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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.api;

/**
 * Handle of a task scheduled with {@link ModuleContext#schedule(Runnable, long, long)}.
 */
public interface TaskHandle {

    /**
     * Cancels the task: it will not run again. A run in progress is not interrupted. Cancelling twice is
     * harmless.
     */
    void cancel();

    /**
     * @return true when the task was cancelled, by {@link #cancel()} or because its Module stopped.
     */
    boolean isCancelled();
}
