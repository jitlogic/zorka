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
package com.example.extension;

import com.jitlogic.zorka.api.ModuleCatalog;

import java.util.ArrayList;
import java.util.List;

/**
 * Catalog of the fixture Extension {@code threads} of {@code EmbeddedThreadsIT}. It has a class loader of its own and
 * exchanges signals with the application {@code ThreadsApp} through latches in the system properties.
 */
public final class ThreadsCatalog implements ModuleCatalog {

    /** Latch: the start creates Modules. */
    public static final String ENTERED = "threads.entered";

    /** Latch: the application's thread is about to load the class with the Module Trigger. */
    public static final String LOADING = "threads.loading";

    /** Latch: the scheduled task of the triggered Module has run. */
    public static final String RAN = "threads.ran";

    @Override
    public List<Entry> entries() {
        List<Entry> entries = new ArrayList<Entry>();
        entries.add(ModuleCatalog.entry("threads/first", "com.example.extension.FirstModule",
                ctx -> new FirstModule(ctx)));
        for (int i = 1; i <= 10; i++) {
            entries.add(ModuleCatalog.entry("threads/slow" + i, "com.example.extension.SlowModule",
                    ctx -> new SlowModule(ctx)));
        }
        entries.add(ModuleCatalog.entry("threads/last", "com.example.extension.LastModule",
                ctx -> new LastModule(ctx)));
        entries.add(ModuleCatalog.entry("threads/triggered", "com.example.extension.TriggeredModule",
                ctx -> new TriggeredModule(ctx), "com.example.embedded.Triggering"));
        return entries;
    }
}
