package com.jitlogic.zorka.core.ext.policy;

/**
 * Classes that count as JDK classes for Extensions. The list is fixed (the agent runs on JDK 8 too, so
 * there is no module-system lookup) and matches binary names by prefix.
 */
public final class JdkPackages {

    private static final String[] PREFIXES = {
        "java.",
        "javax.annotation.processing.", "javax.crypto.", "javax.lang.model.", "javax.management.",
        "javax.naming.", "javax.net.", "javax.script.", "javax.security.auth.", "javax.security.cert.",
        "javax.security.sasl.", "javax.sql.", "javax.tools.", "javax.transaction.xa.", "javax.xml.catalog.",
        "javax.xml.crypto.", "javax.xml.datatype.", "javax.xml.namespace.", "javax.xml.parsers.",
        "javax.xml.stream.", "javax.xml.transform.", "javax.xml.validation.", "javax.xml.xpath.",
        "org.ietf.jgss.", "org.w3c.dom.", "org.xml.sax."
    };

    private JdkPackages() {
    }

    /**
     * @param binaryClassName class name with dots, e.g. {@code java.util.List}
     * @return true if the class belongs to the JDK packages above; false for null
     */
    public static boolean contains(String binaryClassName) {
        if (binaryClassName == null) {
            return false;
        }
        for (String prefix : PREFIXES) {
            if (binaryClassName.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }
}
