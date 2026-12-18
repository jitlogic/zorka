package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.core.ext.policy.PolicyCheck;
import com.jitlogic.zorka.core.ext.policy.PolicyViolation;
import com.jitlogic.zorka.core.ext.policy.PolicyViolation.Kind;
import com.jitlogic.zorka.instrument.test.policy.CoreUsingClass;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Build-time Policy Check: instrumentation packages of zorka-instrument (all but {@code instrument.agent}) may
 * reference only the JDK, the Extension API and each other, and call nothing the policy forbids.
 */
public class InstrumentPolicyUnitTest {

    private static final String PACKAGE = "com/jitlogic/zorka/instrument/";
    private static final String AGENT_PACKAGE = PACKAGE + "agent/";

    private static PolicyCheck policy() {
        return PolicyCheck.extensionPolicy().allowPrefix("com.jitlogic.zorka.instrument.");
    }

    @Test
    public void instrumentationPackagesOfMainOutputHaveNoViolation() throws Exception {
        File root = root(BuiltinModules.class);
        List<byte[]> classes = classFiles(root, PACKAGE, AGENT_PACKAGE);
        assertTrue("no classes found under " + root, !classes.isEmpty());
        List<PolicyViolation> violations = policy().checkClasses(classes);
        assertEquals(describe(violations), 0, violations.size());
    }

    @Test
    public void coreReferenceAndSystemExitAreBothReported() throws Exception {
        File root = root(CoreUsingClass.class);
        List<byte[]> classes = classFiles(root, PACKAGE + "test/policy/CoreUsingClass", null);
        assertEquals(1, classes.size());
        List<PolicyViolation> violations = policy().checkClasses(classes);

        List<PolicyViolation> notAllowed = new ArrayList<PolicyViolation>();
        List<PolicyViolation> forbidden = new ArrayList<PolicyViolation>();
        for (PolicyViolation v : violations) {
            (v.kind() == Kind.NOT_ALLOWED ? notAllowed : forbidden).add(v);
        }
        assertEquals(describe(violations), 1, notAllowed.size());
        assertEquals("com.jitlogic.zorka.core.spy.SpyLib", notAllowed.get(0).target());
        assertEquals(describe(violations), 1, forbidden.size());
        assertEquals(Kind.FORBIDDEN, forbidden.get(0).kind());
        assertEquals("java.lang.System.exit", forbidden.get(0).target());
    }

    private static String describe(List<PolicyViolation> violations) {
        StringBuilder sb = new StringBuilder("Policy violations:");
        for (PolicyViolation v : violations) {
            sb.append("\n  ").append(v);
        }
        return sb.toString();
    }

    /** Class files under {@code root} whose path starts with {@code include} and not with {@code exclude}. */
    private static List<byte[]> classFiles(File root, String include, String exclude) throws IOException {
        Path base = root.toPath();
        List<Path> files = new ArrayList<Path>();
        try (Stream<Path> walk = Files.walk(base)) {
            walk.filter(Files::isRegularFile).forEach(files::add);
        }
        List<byte[]> ret = new ArrayList<byte[]>();
        for (Path f : files) {
            String rel = base.relativize(f).toString().replace(File.separatorChar, '/');
            if (rel.endsWith(".class") && rel.startsWith(include) && (exclude == null || !rel.startsWith(exclude))) {
                ret.add(Files.readAllBytes(f));
            }
        }
        return ret;
    }

    private static File root(Class<?> c) throws Exception {
        return new File(c.getProtectionDomain().getCodeSource().getLocation().toURI());
    }
}
