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
package org.slf4j.impl;

import org.junit.Test;
import org.slf4j.ILoggerFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** slf4j finds {@link ZorkaServiceProvider} through its service file (unrelocated, as in unit tests). */
public class ZorkaServiceProviderUnitTest {

    @Test
    public void testSlf4jBindsToZorkaLoggerFactory() {
        ILoggerFactory factory = LoggerFactory.getILoggerFactory();

        assertSame(ZorkaLoggerFactory.getInstance(), factory);
    }

    @Test
    public void testLoggerFromSlf4jIsZorkaTrapperLogger() {
        Logger logger = LoggerFactory.getLogger("org.slf4j.impl.ZorkaServiceProviderUnitTest");

        assertTrue(logger.getClass().getName(), logger instanceof ZorkaTrapperLogger);
    }
}
