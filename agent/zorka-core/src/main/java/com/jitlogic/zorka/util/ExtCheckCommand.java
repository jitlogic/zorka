package com.jitlogic.zorka.util;

import com.jitlogic.zorka.core.ext.policy.PolicyCheck;
import com.jitlogic.zorka.core.ext.policy.PolicyViolation;

import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.util.List;

/** {@code ext-check <jar>}: checks an Extension jar against the Policy Check. */
public class ExtCheckCommand {

    private ExtCheckCommand() {
    }

    /**
     * @param args full command line, {@code args[0]} is {@code ext-check}
     * @return exit code: 0 passed, 1 violations, 2 usage error or unreadable jar
     */
    public static int run(String[] args, PrintStream out, PrintStream err) {
        if (args.length != 2) {
            err.println("Usage: ext-check <jar>");
            return 2;
        }
        String jar = args[1];
        File file = new File(jar);
        if (!file.isFile()) {
            err.println("ext-check: " + jar + ": no such file");
            return 2;
        }
        List<PolicyViolation> violations;
        try {
            violations = PolicyCheck.extensionPolicy().checkJar(file);
        } catch (IOException e) {
            err.println("ext-check: " + jar + ": " + e);
            return 2;
        }
        for (PolicyViolation v : violations) {
            out.println(v);
        }
        if (violations.isEmpty()) {
            out.println("ext-check: " + jar + ": OK");
            return 0;
        }
        out.println("ext-check: " + jar + ": " + violations.size() + " violation(s)");
        return 1;
    }
}
