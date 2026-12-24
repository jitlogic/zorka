package com.jitlogic.zorka.instrument.db.infinispan;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

/** The fakes of Hot Rod 15.2 ({@code fixtures/hotrod15}), whose class names clash with those of the 14.0 fakes. */
public final class Hotrod15Fakes {

    /** The transport of the fakes, for the application's {@code transport} option. */
    public static final String TRANSPORT = "org.infinispan.client.hotrod.impl.operations.Transport15";

    private Hotrod15Fakes() {
    }

    public static void compileInto(File classes) {
        File sources = new File(System.getProperty("basedir", "."), "src/test/resources/fixtures/hotrod15");
        List<String> args = new ArrayList<String>(Arrays.asList("--release", "8", "-nowarn", "-sourcepath",
            sources.getPath(), "-classpath", System.getProperty("java.class.path"), "-d", classes.getPath()));
        collect(sources, args);
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        assertNotNull("the tests need a JDK", javac);
        assertEquals(0, javac.run(null, null, null, args.toArray(new String[0])));
    }

    private static void collect(File dir, List<String> into) {
        for (File f : dir.listFiles()) {
            if (f.isDirectory()) {
                collect(f, into);
            } else if (f.getName().endsWith(".java")) {
                into.add(f.getPath());
            }
        }
    }
}
