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
package com.jitlogic.zorka.core.test.metrics;

import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;
import org.slf4j.impl.ZorkaTrapperLogger;

import java.util.ArrayList;
import java.util.List;

/** Captures what the agent logs while open: {@code "<LEVEL> <text>"} lines. */
public final class MetricLogCapture implements AutoCloseable {

    private final List<String> lines = new ArrayList<String>();
    private final ZorkaTrapper previous;

    public MetricLogCapture() {
        previous = ZorkaLoggerFactory.getInstance().swapTrapper(new ZorkaTrapper() {
            @Override
            public void trap(ZorkaLogLevel level, String tag, String msg, Throwable e, Object... args) {
                String text = ZorkaTrapperLogger.format(msg, args != null ? args : new Object[0]);
                synchronized (lines) {
                    lines.add(level + " " + text);
                }
            }
        });
        synchronized (lines) {
            lines.clear(); // the swap replays the lines the old trapper held
        }
    }

    /** @return the captured lines of the level that contain the text */
    public List<String> lines(ZorkaLogLevel level, String contains) {
        List<String> res = new ArrayList<String>();
        synchronized (lines) {
            for (String l : lines) {
                if (l.startsWith(level + " ") && l.contains(contains)) {
                    res.add(l);
                }
            }
        }
        return res;
    }

    @Override
    public void close() {
        ZorkaLoggerFactory.getInstance().swapTrapper(previous);
    }
}
