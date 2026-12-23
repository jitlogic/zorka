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
package com.jitlogic.zorka.instrument.spring.async;

import com.jitlogic.zorka.api.Dyn;

/**
 * The {@code executor.name} of a Spring executor: its bean name, else its thread-name prefix. Spring names threads
 * {@code <beanName>-<n>} by default, so the name taken from a worker thread ({@link #threadPrefix}) agrees with it
 * unless a prefix is configured.
 */
final class ExecutorNames {

    private ExecutorNames() {
    }

    /**
     * @param executor a Spring executor, or any object
     * @return the bean name ({@code ExecutorConfigurationSupport}), else the thread-name prefix
     *         ({@code CustomizableThreadCreator}) without one trailing {@code -}; null when it has neither
     */
    static String of(Dyn dyn, Object executor) {
        if (executor == null) {
            return null;
        }
        Object beanName = dyn.get(executor, ".beanName");
        if (beanName instanceof String && !((String) beanName).isEmpty()) {
            return (String) beanName;
        }
        Object prefix = dyn.get(executor, "threadNamePrefix");
        String name = prefix instanceof String ? withoutDash((String) prefix) : "";
        return name.isEmpty() ? null : name;
    }

    /**
     * @return the thread name without its trailing digits and one {@code -} before them; the whole name when nothing
     *         else is left; null for a null or empty name (an unnamed virtual thread)
     */
    static String threadPrefix(String threadName) {
        if (threadName == null || threadName.isEmpty()) {
            return null;
        }
        int end = threadName.length();
        while (end > 0 && threadName.charAt(end - 1) >= '0' && threadName.charAt(end - 1) <= '9') {
            end--;
        }
        String prefix = withoutDash(threadName.substring(0, end));
        return prefix.isEmpty() ? threadName : prefix;
    }

    private static String withoutDash(String s) {
        return s.endsWith("-") ? s.substring(0, s.length() - 1) : s;
    }
}
