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



package com.jitlogic.zorka.common.util;

import org.junit.Test;

import static org.junit.Assert.*;

/**
 * Which receiver class {@link PerClass.Cached} keeps at hand. It sits in this package because the choice shows only
 * in the speed of a handle, never in its answers.
 */
public class PerClassUnitTest {

    private static final class Names extends PerClass.Cached<String> {

        Names() {
            super(new PerClass.Table<String>() {
                @Override
                protected String find(Class<?> receiver) {
                    return receiver.getName();
                }
            });
        }

        /** What the handles do with an object of {@code receiver}. */
        void see(Class<?> receiver) {
            PerClass<String> p = cached(receiver);
            assertEquals(receiver.getName(), (p != null ? p : lookup(receiver)).value);
        }
    }

    @Test
    public void testUsualClassIsCachedAgainAfterManyRareObjects() {
        Names names = new Names();
        for (int i = 0; i < 100; i++) {
            names.see(String.class);
            names.see(Integer.class);
        }
        // one miss in 1024 replaces the class: that none of a million does is out of the question
        for (int i = 0; i < 1000000 && names.cached(String.class) == null; i++) {
            names.see(String.class);
        }
        assertNotNull("the rare class stays cached for good", names.cached(String.class));
    }
}
