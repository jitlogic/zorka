package com.jitlogic.zorka.instrument.annotations;

import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * The Java examples of the annotation guide and reference compile, and the agent takes all their annotations but the
 * one that the reference shows as wrong.
 */
public class DocExamplesUnitTest extends AnnotationsTestBase {

    private static final File DOCS = new File(System.getProperty("basedir", "."), "../../docs");
    private static final String EXAMPLES = "com.example.docs.";
    private static final Pattern BLOCK = Pattern.compile("(?ms)^```java\n(.*?)^```$");
    private static final Pattern DECLARED = Pattern.compile("(?m)^public class (\\w+)");

    /** What the examples use and do not declare. */
    private static final String[][] SUPPORT = {
        {"Order", "public class Order { }"},
        {"Customer", "public class Customer { }"},
        {"Receipt", "public class Receipt { }"},
        {"OrderNotFoundException", "public class OrderNotFoundException extends RuntimeException { }"},
        {"Example", "public class Example {\n"
            + "    Receipt process(Order order) { return null; }\n"
            + "    Receipt place(Order order) { return null; }\n"
            + "    Receipt load(String id) { return null; }\n"
            + "    void writeReport() { }\n"
            + "    int countPending() { return 0; }\n"
            + "}"},
    };

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();

    private final List<String> sources = new ArrayList<String>();

    private void source(String name, String body) throws IOException {
        File file = new File(tmp.getRoot(), name + ".java");
        String text = "package com.example.docs;\nimport com.jitlogic.zorka.annotations.*;\n" + body + "\n";
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
        sources.add(file.getPath());
    }

    /** Writes each Java block of a document as a class; returns their names. */
    private List<String> examples(String document, String prefix) throws IOException {
        String text = new String(Files.readAllBytes(new File(DOCS, document).toPath()), StandardCharsets.UTF_8);
        List<String> names = new ArrayList<String>();
        for (Matcher block = BLOCK.matcher(text); block.find(); ) {
            Matcher declared = DECLARED.matcher(block.group(1));
            boolean whole = declared.find();
            String name = whole ? declared.group(1) : prefix + names.size();
            source(name, whole ? block.group(1)
                : "public class " + name + " extends Example {\n" + block.group(1) + "}");
            names.add(name);
        }
        assertFalse("no Java example in " + document, names.isEmpty());
        return names;
    }

    private File compile() throws IOException {
        File classes = tmp.newFolder("classes");
        List<String> args = new ArrayList<String>(Arrays.asList("--release", "8", "-parameters", "-classpath",
            System.getProperty("java.class.path"), "-d", classes.getPath()));
        args.addAll(sources);
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        assertNotNull("the tests need a JDK", javac);
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        int result = javac.run(null, null, errors, args.toArray(new String[0]));
        assertEquals(errors.toString(), 0, result);
        return classes;
    }

    @Test
    public void examplesCompileAndTheirAnnotationsAreTaken() throws Exception {
        List<String> names = new ArrayList<String>(examples("ANNOTATIONS_GUIDE.md", "Guide"));
        names.addAll(examples("ANNOTATIONS_REF.md", "Reference"));
        for (String[] support : SUPPORT) {
            source(support[0], support[1]);
        }
        File classes = compile();

        List<String> warnings = new ArrayList<String>();
        for (String name : names) {
            // examples declare the same metric with different labels, so each gets an agent of its own
            start();
            new TransformingLoader(f.agent(), classes, EXAMPLES).loadClass(EXAMPLES + name);
            warnings.addAll(problems());
            stopAgent();
        }

        assertEquals(String.join("\n", warnings), 1, warnings.size());
        // the wrong example of the reference; its number depends on the examples above it
        String expected = "Annotation @Attr(\"order.status\") of " + EXAMPLES + "Reference";
        assertTrue(warnings.get(0), warnings.get(0).contains(expected) && warnings.get(0).contains(".place("));
    }
}
