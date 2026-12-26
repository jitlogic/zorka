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

/** Starts the Agent; while that start has just registered the transformer, another thread starts it too. */
public final class StartBesideApp {

    private StartBesideApp() {
    }

    public static void main(String[] args) throws Exception {
        TestLauncher.afterAddTransformer(() -> {
            Thread other = new Thread(() -> App.sayRefusedStart(() -> TestLauncher.startHere(TestLauncher.request())));
            other.start();
            try {
                other.join(30000);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            App.say("answered while the first was running", !other.isAlive());
        });

        App.say("first", TestLauncher.start(TestLauncher.request()));

        App.sayTransformers();
        App.sayCounted(AgentView.embedded(), 3);
    }
}
