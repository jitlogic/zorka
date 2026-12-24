package com.jitlogic.zorka.instrument.db.redis;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

/** The fakes of Jedis 8.0 ({@code fixtures/jedis8}), whose class names clash with those of the 4.3 fakes. */
final class Jedis8Fakes {

    private Jedis8Fakes() {
    }

    static void compileInto(File classes) {
        File sources = new File(System.getProperty("basedir", "."), "src/test/resources/fixtures/jedis8");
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
