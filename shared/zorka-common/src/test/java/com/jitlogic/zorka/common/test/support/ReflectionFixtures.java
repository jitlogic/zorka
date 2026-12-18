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

package com.jitlogic.zorka.common.test.support;

/** Receivers for reflection tests: the classes are not visible to the tests, only the objects are. */
public class ReflectionFixtures {

    public static Object hidden() {
        return new HiddenNamed();
    }

    public static Class<?> hiddenClass() {
        return HiddenNamed.class;
    }
}

class HiddenNamed implements Named {

    private String secret = "s3cret";

    public String getName() {
        return "hidden";
    }

    public static int total() {
        return 7;
    }
}
