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

import java.lang.instrument.Instrumentation;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Opens the JDK-internal packages that HTTP client Probes read reflectively ({@code HttpURLConnection.responseCode},
 * {@code MultiExchange.request}, {@code Exchange.multi}, {@code HttpRequestImpl.setSystemHeader}) to the agent's
 * module, at start, on Java 9+: one {@code Instrumentation.redefineModule} per package, with reads. Probes on these
 * classes run without it; only reflection needs it. Written with reflection, as the agent compiles for Java 8, where
 * there are no modules and nothing is done. A module the runtime does not have is skipped; each package gives one
 * {@code ZORKA:} line to the caller's sink, opened or not.
 */
final class JdkModuleOpener {

    /** Module and package pairs. */
    static final String[][] PACKAGES = {{"java.base", "java.net"}, {"java.net.http", "jdk.internal.net.http"}};

    private JdkModuleOpener() {
    }

    static void open(Instrumentation inst, Consumer<String> sink, String[][] packages) {
        Object agent;
        Object layer;
        Method findModule;
        Method redefine;
        try {
            agent = Class.class.getMethod("getModule").invoke(JdkModuleOpener.class);
            Class<?> layerClass = Class.forName("java.lang.ModuleLayer");
            layer = layerClass.getMethod("boot").invoke(null);
            findModule = layerClass.getMethod("findModule", String.class);
            redefine = Instrumentation.class.getMethod("redefineModule", Class.forName("java.lang.Module"), Set.class,
                Map.class, Map.class, Set.class, Map.class);
        } catch (NoSuchMethodException | ClassNotFoundException e) {
            return; // Java 8: no modules
        } catch (ReflectiveOperationException | RuntimeException e) {
            sink.accept("ZORKA: cannot open JDK packages: " + e);
            return;
        }
        for (String[] p : packages) {
            String name = p[0] + "/" + p[1];
            try {
                Object m = findModule.invoke(layer, p[0]);
                if (!(m instanceof Optional) || !((Optional<?>) m).isPresent()) {
                    continue;
                }
                Set<Object> to = Collections.singleton(agent);
                redefine.invoke(inst, ((Optional<?>) m).get(), to, Collections.emptyMap(),
                    Collections.singletonMap(p[1], to), Collections.emptySet(), Collections.emptyMap());
                sink.accept("ZORKA: opened " + name + " to the agent");
            } catch (InvocationTargetException e) {
                Throwable c = e.getCause() != null ? e.getCause() : e;
                sink.accept("ZORKA: cannot open " + name + ": " + c.getMessage());
            } catch (ReflectiveOperationException | RuntimeException e) {
                sink.accept("ZORKA: cannot open " + name + ": " + e.getMessage());
            }
        }
    }
}
