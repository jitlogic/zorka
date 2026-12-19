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
package com.jitlogic.zorka.agent;

import org.slf4j.LoggerFactory;

/**
 * The application of {@link Slf4jIsolationIT}: compiled against slf4j only, run with its own slf4j and Logback on the
 * classpath. Logs one marked line and prints the class of the logger factory its slf4j bound to.
 */
public class Slf4jIsolationApp {

    public static void main(String[] args) {
        LoggerFactory.getLogger("com.example.isolation.App").info(args[0]);
        System.out.println("APP-LOGGER-FACTORY " + LoggerFactory.getILoggerFactory().getClass().getName());
    }
}
