package com.jitlogic.zorka.instrument.jms;

import com.jitlogic.zorka.core.spy.SpyClassTransformer;
import com.jitlogic.zorka.core.spy.SpyContext;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

/**
 * The matchers of the {@code jms} Probes on generated class bytes shaped like the real clients, per namespace: an
 * ActiveMQ Classic producer ({@code MessageProducer} only on its superclass), an Artemis consumer
 * ({@code MessageConsumer} only through {@code QueueReceiver}), a Spring listener adapter
 * ({@code SessionAwareMessageListener} only on its superclass) and a {@code JMSProducer}. The classes are
 * transformed by the agent's transformer, never defined; the result is which Probe instruments which method.
 */
@RunWith(Parameterized.class)
public class JmsMatchersUnitTest {

    private static final String SPRING_LISTENER = "org/springframework/jms/listener/SessionAwareMessageListener";
    private static final String PKG = "com/example/jms/";

    @Parameterized.Parameters(name = "{0}")
    public static Collection<Object[]> namespaces() {
        return Arrays.asList(new Object[][]{{"javax"}, {"jakarta"}});
    }

    private final String ns;
    private final String p;
    private final String up;
    private final Map<String, byte[]> classes = new HashMap<String, byte[]>();
    private InstrumentFixture fixture;

    public JmsMatchersUnitTest(String ns) {
        this.ns = ns;
        this.p = ns + "/jms/";
        this.up = ns.toUpperCase() + "_JMS_";
    }

    @Before
    public void setUp() {
        fixture = InstrumentFixture.builder().tracer(false).modules("jms").start();
        api();
        subjects();
    }

    @After
    public void tearDown() {
        fixture.close();
    }

    // Descriptors

    private String t(String simple) {
        return "L" + p + simple + ";";
    }

    private String msg() {
        return t("Message");
    }

    // Generated classes

    private void iface(String name, String... supers) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT, name, null,
            "java/lang/Object", supers);
        cw.visitEnd();
        classes.put(name, cw.toByteArray());
    }

    /** A public class whose methods ({@code name}, {@code descriptor} pairs) return null, 0 or nothing. */
    private void type(String name, String superName, String[] ifaces, String... methods) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, name, null, superName, ifaces);
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        for (int i = 0; i < methods.length; i += 2) {
            String desc = methods[i + 1];
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methods[i], desc, null, null);
            mv.visitCode();
            char r = desc.charAt(desc.indexOf(')') + 1);
            if (r == 'V') {
                mv.visitInsn(Opcodes.RETURN);
            } else if (r == 'L' || r == '[') {
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ARETURN);
            } else {
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitInsn(Opcodes.IRETURN);
            }
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        classes.put(name, cw.toByteArray());
    }

    private void api() {
        iface(p + "MessageProducer");
        iface(p + "QueueSender", p + "MessageProducer");
        iface(p + "TopicPublisher", p + "MessageProducer");
        iface(p + "MessageConsumer");
        iface(p + "QueueReceiver", p + "MessageConsumer");
        iface(p + "MessageListener");
        iface(p + "JMSProducer");
        iface(SPRING_LISTENER);
    }

    private String subject(String simple) {
        return PKG + ns + "/" + simple;
    }

    private void subjects() {
        String m = msg();
        String d = t("Destination");
        String cl = t("CompletionListener");
        // ActiveMQ Classic: ActiveMQMessageProducerSupport implements MessageProducer
        type(subject("ProducerSupport"), "java/lang/Object", new String[]{p + "MessageProducer"},
            "send", "(" + m + ")V",
            "send", "(" + m + "IIJ)V",
            "send", "(" + d + m + ")V",
            "getDestination", "()" + d);
        // ActiveMQMessageProducer extends it, no JMS interface of its own
        type(subject("Producer"), subject("ProducerSupport"), null,
            "send", "(" + d + m + "IIJ)V",
            "send", "(" + m + cl + ")V",
            "send", "(" + d + m + cl + ")V",
            "send", "(" + d + m + "IIJ" + cl + ")V",
            "send", "(" + d + m + "IIJZZLorg/apache/activemq/AsyncCallback;)V",
            "getDeliveryMode", "()I");
        type(subject("QueueSenderImpl"), subject("Producer"), new String[]{p + "QueueSender"},
            "send", "(" + t("Queue") + m + ")V",
            "send", "(" + t("Queue") + m + "IIJ)V",
            "getQueue", "()" + t("Queue"));
        type(subject("TopicPublisherImpl"), subject("Producer"), new String[]{p + "TopicPublisher"},
            "publish", "(" + m + ")V",
            "publish", "(" + m + "IIJ)V",
            "publish", "(" + t("Topic") + m + ")V",
            "publish", "(" + t("Topic") + m + "IIJ)V",
            "getTopic", "()" + t("Topic"));
        // Artemis: ActiveMQMessageConsumer implements QueueReceiver, TopicSubscriber
        type(subject("Consumer"), "java/lang/Object", new String[]{p + "QueueReceiver"},
            "receive", "()" + m,
            "receive", "(J)" + m,
            "receiveNoWait", "()" + m,
            "receiveBody", "(Ljava/lang/Class;)Ljava/lang/Object;",
            "getMessageSelector", "()Ljava/lang/String;");
        // Spring: AbstractAdaptableMessageListener implements MessageListener, SessionAwareMessageListener
        type(subject("AdapterBase"), "java/lang/Object", new String[]{p + "MessageListener", SPRING_LISTENER},
            "onMessage", "(" + m + ")V",
            "onMessage", "(" + m + t("Session") + ")V");
        // MessagingMessageListenerAdapter extends it (SessionAwareMessageListener only through the superclass)
        type(subject("MessagingAdapter"), subject("AdapterBase"), null,
            "onMessage", "(" + m + t("Session") + ")V",
            "getMessageConverter", "()Ljava/lang/Object;");
        // ActiveMQJMSProducer implements JMSProducer
        type(subject("JmsProducerImpl"), "java/lang/Object", new String[]{p + "JMSProducer"},
            "send", "(" + d + m + ")" + t("JMSProducer"),
            "send", "(" + d + "Ljava/lang/String;)" + t("JMSProducer"),
            "getDeliveryMode", "()I");
    }

    /** Serves the generated classes as resources; loads nothing. */
    private final ClassLoader loader = new ClassLoader(null) {
        @Override
        public InputStream getResourceAsStream(String name) {
            byte[] b = name.endsWith(".class") ? classes.get(name.substring(0, name.length() - 6)) : null;
            return b != null ? new ByteArrayInputStream(b) : null;
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            throw new AssertionError("Matching loaded class " + name);
        }
    };

    /** @return method name and descriptor to the Probes that instrumented it, for one generated class */
    private Map<String, String> probes(String simple) throws Exception {
        String name = subject(simple);
        SpyClassTransformer tf = fixture.agent().getClassTransformer();
        tf.transform(loader, name, null, null, classes.get(name));
        Map<String, TreeSet<String>> found = new TreeMap<String, TreeSet<String>>();
        for (int id = 1, misses = 0; misses < 100; id++) {
            SpyContext ctx = tf.getContext(id);
            if (ctx == null) {
                misses++;
                continue;
            }
            if (ctx.getClassName().equals(name.replace('/', '.'))) {
                String key = ctx.getMethodName() + ctx.getMethodSignature();
                TreeSet<String> s = found.get(key);
                if (s == null) {
                    found.put(key, s = new TreeSet<String>());
                }
                s.add(ctx.getSpyDefinition().getName());
            }
        }
        Map<String, String> ret = new TreeMap<String, String>();
        for (Map.Entry<String, TreeSet<String>> e : found.entrySet()) {
            ret.put(e.getKey(), String.join(",", e.getValue()));
        }
        return ret;
    }

    private Map<String, String> expected(String... kv) {
        Map<String, String> ret = new TreeMap<String, String>();
        for (int i = 0; i < kv.length; i += 2) {
            ret.put(kv[i], kv[i + 1].startsWith("SPRING") ? kv[i + 1] : up + kv[i + 1]);
        }
        return ret;
    }

    @Test
    public void classicProducerSupportImplementingMessageProducer() throws Exception {
        String m = msg();
        assertEquals(expected(
            "send(" + m + ")V", "SEND",
            "send(" + m + "IIJ)V", "SEND",
            "send(" + t("Destination") + m + ")V", "SEND_TO"), probes("ProducerSupport"));
    }

    @Test
    public void classicProducerWithMessageProducerOnTheSuperclassOnly() throws Exception {
        String m = msg();
        String d = t("Destination");
        String cl = t("CompletionListener");
        assertEquals(expected(
            "send(" + d + m + "IIJ)V", "SEND_TO",
            "send(" + m + cl + ")V", "SEND",
            "send(" + d + m + cl + ")V", "SEND_TO",
            "send(" + d + m + "IIJ" + cl + ")V", "SEND_TO",
            "send(" + d + m + "IIJZZLorg/apache/activemq/AsyncCallback;)V", "SEND_TO"), probes("Producer"));
    }

    @Test
    public void queueSenderAndTopicPublisherOverloads() throws Exception {
        String m = msg();
        assertEquals(expected(
            "send(" + t("Queue") + m + ")V", "SEND_TO",
            "send(" + t("Queue") + m + "IIJ)V", "SEND_TO"), probes("QueueSenderImpl"));
        assertEquals(expected(
            "publish(" + m + ")V", "SEND",
            "publish(" + m + "IIJ)V", "SEND",
            "publish(" + t("Topic") + m + ")V", "SEND_TO",
            "publish(" + t("Topic") + m + "IIJ)V", "SEND_TO"), probes("TopicPublisherImpl"));
    }

    @Test
    public void artemisConsumerWithMessageConsumerOnlyThroughQueueReceiver() throws Exception {
        String m = msg();
        assertEquals(expected(
            "receive()" + m, "RECEIVE",
            "receive(J)" + m, "RECEIVE",
            "receiveNoWait()" + m, "RECEIVE"), probes("Consumer"));
    }

    @Test
    public void springAdapters() throws Exception {
        String m = msg();
        String s = t("Session");
        assertEquals(expected(
            "onMessage(" + m + ")V", "LISTENER",
            "onMessage(" + m + s + ")V", "SPRING_JMS_SESSION_LISTENER"), probes("AdapterBase"));
        assertEquals(expected(
            "onMessage(" + m + s + ")V", "SPRING_JMS_SESSION_LISTENER"), probes("MessagingAdapter"));
    }

    @Test
    public void jmsProducerSendOfAMessageOnly() throws Exception {
        assertNotNull(classes.get(subject("JmsProducerImpl")));
        assertEquals(expected(
            "send(" + t("Destination") + msg() + ")" + t("JMSProducer"), "PRODUCER_SEND"),
            probes("JmsProducerImpl"));
    }
}
