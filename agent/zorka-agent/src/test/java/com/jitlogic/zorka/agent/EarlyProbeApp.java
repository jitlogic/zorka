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
package com.jitlogic.zorka.agent;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/**
 * The forked application of {@link AgentStartOrderIT}: {@code <agent log> <seconds>}. Calls {@code Properties.list}
 * until the Probe of the fixture Extension has logged a call or the time is over, and prints which of the two.
 */
public class EarlyProbeApp {

    static final String MARKER = "EARLY-PROBE-CALLED";
    static final String SEEN = "PROBE SEEN";
    static final String NOT_SEEN = "PROBE NOT SEEN";

    public static void main(String[] args) throws Exception {
        Path log = Paths.get(args[0]);
        long end = System.nanoTime() + Long.parseLong(args[1]) * 1000000000L;
        PrintStream discard = new PrintStream(new OutputStream() {
            @Override
            public void write(int b) {
            }
        });
        boolean seen = false;
        while (!seen && System.nanoTime() - end < 0) {
            new Properties().list(discard);
            Thread.sleep(50);
            seen = logged(log);
        }
        System.out.println(seen ? SEEN : NOT_SEEN);
    }

    private static boolean logged(Path log) throws IOException {
        return Files.isRegularFile(log)
                && new String(Files.readAllBytes(log), StandardCharsets.UTF_8).contains(MARKER);
    }
}
