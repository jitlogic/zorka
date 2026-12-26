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

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;

import java.util.concurrent.CountDownLatch;

/** Created by a Module Trigger. Its task is the first one that is scheduled in the JVM, so it constructs a thread. */
public final class TriggeredModule extends AgentModule {

    public TriggeredModule(ModuleContext ctx) {
        super(ctx);
        CountDownLatch ran = (CountDownLatch) System.getProperties().get(ThreadsCatalog.RAN);
        ctx.schedule(ran::countDown, 100, 0);
    }
}
