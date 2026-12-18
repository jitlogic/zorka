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
package com.jitlogic.zorka.core;


public interface ZorkaControlMBean {

    String getHostname();

    long getTracerMinMethodTime();

    void setTracerMinMethodTime(long t);

    long getTracerMinTraceTime();

    void setTracerMinTraceTime(long t);

    long getTracerMaxTraceRecords();

    void setTracerMaxTraceRecords(long t);

    String listTracerIncludes();

    /** @return JSON array of Extensions with status and error counts (as the {@code zorka.extensions} key) */
    String getExtensions();

    /** @return JSON object of Module ids (built-in and Extension) with their error counts, for Modules with errors */
    String getModuleErrors();

    void reload();

}
