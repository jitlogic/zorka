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

import com.jitlogic.zorka.api.ModuleLog;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapperLogger;

/**
 * {@link ModuleLog} of one Module: traps messages into the agent log with the Module id as tag, as
 * {@code ZorkaLib.log} does. Debug messages follow the level of logger {@code com.jitlogic.zorka.mod.<id>}
 * ({@code log} and {@code log.<prefix>} keys). {@code {}} placeholders of a message are filled from the arguments
 * (as the agent's slf4j loggers do) before it is trapped, so the trapper gets a finished text and no arguments.
 */
public class ModuleLogImpl implements ModuleLog {

    public static final String LOGGER_PREFIX = "com.jitlogic.zorka.mod.";

    private final String tag;
    private final Logger levels;

    public ModuleLogImpl(String moduleId) {
        this.tag = moduleId;
        this.levels = LoggerFactory.getLogger(LOGGER_PREFIX + moduleId);
    }

    @Override
    public boolean isDebugEnabled() {
        return levels.isDebugEnabled();
    }

    @Override
    public void debug(String message, Object... args) {
        if (isDebugEnabled()) {
            trap(ZorkaLogLevel.DEBUG, message, args);
        }
    }

    @Override
    public void info(String message, Object... args) {
        trap(ZorkaLogLevel.INFO, message, args);
    }

    @Override
    public void warn(String message, Object... args) {
        trap(ZorkaLogLevel.WARN, message, args);
    }

    @Override
    public void error(String message, Object... args) {
        trap(ZorkaLogLevel.ERROR, message, args);
    }

    private void trap(ZorkaLogLevel level, String message, Object... argv) {
        Throwable ex = null;
        Object[] args = argv != null ? argv : new Object[0];
        if (args.length > 0 && args[args.length - 1] instanceof Throwable) {
            ex = (Throwable) args[args.length - 1];
            args = args.length > 1 ? ZorkaUtil.clipArray(args, -1) : new Object[0];
        }
        String text = ZorkaTrapperLogger.format(message != null ? message : "null", args);
        ZorkaLoggerFactory.getInstance().getTrapper().trap(level, tag, text, ex);
    }
}
