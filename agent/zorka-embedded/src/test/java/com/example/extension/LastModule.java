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
import java.util.concurrent.TimeUnit;

/** Keeps the start from ending before the application's thread is about to load the class with the Module Trigger. */
public final class LastModule extends AgentModule {

    public LastModule(ModuleContext ctx) throws InterruptedException {
        super(ctx);
        if (!((CountDownLatch) System.getProperties().get(ThreadsCatalog.LOADING)).await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("the application's thread did not come");
        }
    }
}
