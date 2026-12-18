package com.jitlogic.zorka.core.test.ext.policy;

import com.jitlogic.zorka.core.ext.policy.JdkPackages;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class JdkPackagesUnitTest {

    private static final String[] JDK = {
        "java.lang.String", "java.util.concurrent.atomic.AtomicLong", "java.sql.Connection",
        "javax.annotation.processing.Processor", "javax.crypto.Cipher", "javax.lang.model.SourceVersion",
        "javax.management.ObjectName", "javax.naming.Context", "javax.net.ssl.SSLContext",
        "javax.script.ScriptEngine", "javax.security.auth.Subject", "javax.security.cert.Certificate",
        "javax.security.sasl.Sasl", "javax.sql.DataSource", "javax.tools.JavaCompiler",
        "javax.transaction.xa.XAResource", "javax.xml.catalog.Catalog", "javax.xml.crypto.Data",
        "javax.xml.datatype.Duration", "javax.xml.namespace.QName", "javax.xml.parsers.SAXParser",
        "javax.xml.stream.XMLStreamReader", "javax.xml.transform.Transformer", "javax.xml.validation.Schema",
        "javax.xml.xpath.XPath", "org.ietf.jgss.GSSContext", "org.w3c.dom.Node", "org.xml.sax.Attributes"
    };

    private static final String[] NOT_JDK = {
        "javax.servlet.Servlet", "javax.jms.Message", "javax.ejb.Stateless", "javax.ws.rs.Path",
        "javax.xml.bind.X", "javax.xml.ws.Service", "javax.xml.soap.SOAPMessage",
        "javax.swing.JFrame", "javax.imageio.ImageIO", "javax.sound.sampled.Clip", "javax.print.PrintService",
        "javax.rmi.PortableRemoteObject", "javax.annotation.PostConstruct",
        "sun.misc.Unsafe", "com.sun.management.OperatingSystemMXBean", "jdk.internal.misc.Unsafe",
        "javaxfoo.X", "javafoo.X", "com.jitlogic.zorka.api.Spy", "org.objectweb.asm.ClassReader", "X"
    };

    @Test
    public void testJdkClassesAreRecognized() {
        for (String name : JDK) {
            assertTrue(name, JdkPackages.contains(name));
        }
    }

    @Test
    public void testNonJdkClassesAreRejected() {
        for (String name : NOT_JDK) {
            assertFalse(name, JdkPackages.contains(name));
        }
        assertFalse(JdkPackages.contains(null));
    }
}
