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

import java.util.TreeSet;

/** Starts the Agent with the settings of the test. With the argument {@code sockets} it also looks for open ones. */
public final class StartApp {

    private StartApp() {
    }

    public static void main(String[] args) throws Exception {
        boolean sockets = args.length > 0 && args[0].equals("sockets");
        TreeSet<String> before = sockets ? App.sockets() : null;
        App.say("loaded before", App.loaded("com.example.embedded.", StartApp.class.getClassLoader()));

        App.say("reason", TestLauncher.start(TestLauncher.request()));

        App.sayTransformers();
        App.say("agent", AgentView.embedded() != null);
        App.sayCounted(AgentView.embedded(), 3);
        App.sayAgentThreads(StartApp.class.getClassLoader());
        if (sockets) {
            TreeSet<String> opened = new TreeSet<String>();
            for (int i = 0; i < 10; i++) {
                opened.addAll(App.sockets());
                Thread.sleep(500);
            }
            opened.removeAll(before);
            App.say("sockets", opened);
        }
        // last: the platform MBean server may open a socket of the JDK
        App.sayZorkaControl();
    }
}
