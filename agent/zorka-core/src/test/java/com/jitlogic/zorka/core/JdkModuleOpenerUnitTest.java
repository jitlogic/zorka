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

package com.jitlogic.zorka.core;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

/** The JDK package opens of {@code premain}, on a recording {@code Instrumentation} (tests run on Java 9+). */
public class JdkModuleOpenerUnitTest {

    private final List<Object[]> calls = new ArrayList<Object[]>();
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    private Instrumentation inst(final RuntimeException failure) {
        return (Instrumentation) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[]{Instrumentation.class}, (proxy, method, args) -> {
                if ("redefineModule".equals(method.getName())) {
                    calls.add(args);
                    if (failure != null) {
                        throw failure;
                    }
                }
                return null;
            });
    }

    private String[] lines() {
        String s = new String(out.toByteArray()).trim();
        return s.isEmpty() ? new String[0] : s.split("\\r?\\n");
    }

    private static Object module(Class<?> c) throws Exception {
        Method m = Class.class.getMethod("getModule");
        return m.invoke(c);
    }

    @Test
    public void opensBothPackagesToTheAgentsModuleWithOneLineEach() throws Exception {
        JdkModuleOpener.open(inst(null), new PrintStream(out, true)::println, JdkModuleOpener.PACKAGES);

        assertEquals(2, calls.size());
        Object agent = module(JdkModuleOpener.class);
        Object[] base = calls.get(0);
        assertSame(module(Object.class), base[0]);
        assertEquals(Collections.singleton(agent), base[1]);
        assertEquals(Collections.singletonMap("java.net", Collections.singleton(agent)), base[3]);
        assertTrue(((Map<?, ?>) base[2]).isEmpty());
        assertTrue(((Set<?>) base[4]).isEmpty());
        assertTrue(((Map<?, ?>) base[5]).isEmpty());
        assertEquals(Collections.singletonMap("jdk.internal.net.http", Collections.singleton(agent)), calls.get(1)[3]);
        assertArrayEquals(new String[]{"ZORKA: opened java.base/java.net to the agent",
            "ZORKA: opened java.net.http/jdk.internal.net.http to the agent"}, lines());
    }

    @Test
    public void anAbsentModuleGivesNoCallAndNoLine() {
        JdkModuleOpener.open(inst(null), new PrintStream(out, true)::println, new String[][]{{"no.such.module", "x.y"}});

        assertTrue(calls.isEmpty());
        assertEquals(0, lines().length);
    }

    @Test
    public void aFailureGivesOneLinePerPackageAndNoException() {
        JdkModuleOpener.open(inst(new IllegalArgumentException("not modifiable")), new PrintStream(out, true)::println,
            new String[][]{{"java.base", "java.net"}});

        assertEquals(1, calls.size());
        assertArrayEquals(new String[]{"ZORKA: cannot open java.base/java.net: not modifiable"}, lines());
    }
}
