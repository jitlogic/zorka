package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyException;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyInfo;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyQuery;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Resolves the item keys of Zabbix templates against a {@link ZabbixKeyRegistry}, with the agent's own key parser.
 * Only agent items are checked (types 0 and 7); graph items and trigger expressions are not item definitions.
 */
final class TemplateKeyChecker {

    /** A key of a template that does not resolve. */
    static final class Failure {
        final String path;
        final String key;
        final String reason;

        Failure(String path, String key, String reason) {
            this.path = path;
            this.key = key;
            this.reason = reason;
        }

        @Override
        public String toString() {
            return path + ": " + key + ": " + reason;
        }
    }

    private static final String PREFIX = "template-test";

    private TemplateKeyChecker() {
    }

    /**
     * @param dir  directory searched for {@code *.xml} files, recursively
     * @param keys the registry the keys must resolve in
     * @return the keys that do not resolve, files in path order (a file without agent items is one failure)
     * @throws IllegalArgumentException when {@code dir} is not a directory
     */
    static List<Failure> check(File dir, ZabbixKeyRegistry keys) {
        if (!dir.isDirectory()) {
            throw new IllegalArgumentException("Not a directory: " + dir.getAbsolutePath());
        }
        List<String> paths = new ArrayList<String>();
        collect(dir, "", paths);
        List<Failure> failures = new ArrayList<Failure>();
        for (String path : paths) {
            checkFile(new File(dir, path), path, keys, failures);
        }
        return failures;
    }

    private static void collect(File dir, String rel, List<String> out) {
        File[] files = dir.listFiles();
        if (files == null) {
            throw new IllegalArgumentException("Cannot list " + dir.getAbsolutePath());
        }
        Arrays.sort(files);
        for (File f : files) {
            if (f.isDirectory()) {
                collect(f, rel + f.getName() + "/", out);
            } else if (f.getName().endsWith(".xml")) {
                out.add(rel + f.getName());
            }
        }
    }

    private static void checkFile(File file, String path, ZabbixKeyRegistry keys, List<Failure> failures) {
        Document doc;
        try {
            doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file);
        } catch (Exception e) {
            failures.add(new Failure(path, "-", "not parseable: " + e));
            return;
        }
        int checked = 0;
        NodeList all = doc.getElementsByTagName("*");
        for (int i = 0; i < all.getLength(); i++) {
            Element e = (Element) all.item(i);
            String type = field(e, "type");
            String key = field(e, "key");
            if (type == null || key == null) {
                continue;
            }
            if (!"0".equals(type) && !"7".equals(type)) {
                continue;
            }
            checked++;
            String reason = resolve(key, keys);
            if (reason != null) {
                failures.add(new Failure(path, key, reason));
            }
        }
        if (checked == 0) {
            failures.add(new Failure(path, "-", "no agent items"));
        }
    }

    /** Text of the child element or the attribute of that name (trimmed); null when there is neither. */
    private static String field(Element e, String name) {
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element && name.equals(n.getNodeName())) {
                return n.getTextContent().trim();
            }
        }
        return e.hasAttribute(name) ? e.getAttribute(name).trim() : null;
    }

    /** @return why the key does not resolve, or null */
    private static String resolve(String key, ZabbixKeyRegistry keys) {
        try {
            String text = key.replace("{#ZORKA}", "*");
            ZabbixKeyQuery q = ZabbixKeyQuery.parse(text, null);
            if (!q.args().isEmpty() && "*".equals(q.args().get(0).text())) {
                q = ZabbixKeyQuery.parse(text, PREFIX);
            }
            ZabbixKeyInfo info = keys.lookup(q.name());
            if (info == null) {
                return "unknown key";
            }
            int n = q.args().size();
            if (!info.accepts(n)) {
                return "wrong number of arguments: " + n + " (key takes " + takes(info) + ")";
            }
            return null;
        } catch (ZabbixKeyException e) {
            return e.getMessage();
        }
    }

    private static String takes(ZabbixKeyInfo info) {
        if (info.maxArgs() < 0) {
            return info.minArgs() + " or more";
        }
        return info.minArgs() == info.maxArgs() ? String.valueOf(info.minArgs()) : info.minArgs() + ".." + info.maxArgs();
    }
}
