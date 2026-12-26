/*
 * Copyright 2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.example.embedded;

import com.jitlogic.zorka.embedded.fork.TestLauncher;

import java.lang.ref.WeakReference;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.List;
import java.util.function.BiFunction;

/** Starts the Agent and uses the Bridge from a class loader with parent null, which finds it by name. */
public final class BridgeApp {

    private BridgeApp() {
    }

    public static void main(String[] args) throws Exception {
        App.say("reason", TestLauncher.start(TestLauncher.request()));

        WeakReference<ClassLoader> loader = use();

        for (int i = 0; i < 500 && loader.get() != null; i++) {
            System.gc();
            Thread.sleep(20);
        }
        App.say("loader collected", loader.get() == null);
    }

    /** In a method of its own: its local variables hold the loader. */
    @SuppressWarnings("unchecked")
    private static WeakReference<ClassLoader> use() throws Exception {
        URL classes = BridgeApp.class.getProtectionDomain().getCodeSource().getLocation();
        ClassLoader loader = new URLClassLoader(new URL[] {classes}, null);
        BiFunction<String, Object, Object> app = (BiFunction<String, Object, Object>) loader
                .loadClass("com.example.embedded.bridge.AppSide").getConstructor(Class.class).newInstance((Object) null);

        App.say("unknown service", app.apply("find", "unknown"));
        Runnable removal = (Runnable) app.apply("provide", "unknown");
        removal.run();

        Runnable end = (Runnable) app.apply("subscribe", "metrics");
        App.say("calls before subscribe returned", ((List<?>) app.apply("received", null)).size());
        end.run();
        end.run();
        return new WeakReference<ClassLoader>(loader);
    }
}
