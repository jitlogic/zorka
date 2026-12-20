package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyException;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyInfo;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyQuery;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Checks the Zabbix 7.0 YAML templates of a directory ({@code zorka_<owner>.yaml}, templates {@code Zorka <owner>} and
 * {@code Zorka <owner> active}): agent item, discovery rule and item prototype keys resolve in a
 * {@link ZabbixKeyRegistry} with the agent's own key parser; the passive template has only passive agent entities, the
 * active one only active ones, both the same keys; every {@code uuid} is a UUIDv4 in Zabbix form, unique across the
 * files (the template group's UUID is checked for form only: every file declares the same group).
 */
final class TemplateKeyChecker {

    /** A defect of a template file: {@code <file>: <template>: <key>: <reason>} ({@code -} for none). */
    static final class Failure {
        final String path;
        final String template;
        final String key;
        final String reason;

        Failure(String path, String template, String key, String reason) {
            this.path = path;
            this.template = template;
            this.key = key;
            this.reason = reason;
        }

        @Override
        public String toString() {
            return path + ": " + template + ": " + key + ": " + reason;
        }
    }

    /** An item, discovery rule or item prototype of a template. */
    static final class Entity {
        final String key;
        final String type;
        final Map<?, ?> map;

        Entity(Map<?, ?> map) {
            this.map = map;
            this.key = text(map.get("key"));
            this.type = map.containsKey("type") ? text(map.get("type")) : PASSIVE;
        }

        boolean agent() {
            return PASSIVE.equals(type) || ACTIVE.equals(type);
        }
    }

    static final String PASSIVE = "ZABBIX_PASSIVE";
    static final String ACTIVE = "ZABBIX_ACTIVE";
    static final String PREFIX = "zorka_";
    static final String SUFFIX = ".yaml";

    private static final Pattern UUID = Pattern.compile("[0-9a-f]{12}4[0-9a-f]{3}[89ab][0-9a-f]{15}");

    private TemplateKeyChecker() {
    }

    /**
     * @param dir  directory whose {@code *.yaml} files are checked (not recursively), in name order
     * @param keys the registry the keys must resolve in
     * @return the defects, files in name order
     * @throws IllegalArgumentException when {@code dir} is not a directory
     */
    static List<Failure> check(File dir, ZabbixKeyRegistry keys) {
        List<Failure> failures = new ArrayList<Failure>();
        Set<String> uuids = new HashSet<String>();
        for (File f : files(dir)) {
            checkFile(f, keys, uuids, failures);
        }
        return failures;
    }

    /** @return the {@code *.yaml} files of {@code dir}, in name order */
    static List<File> files(File dir) {
        if (!dir.isDirectory()) {
            throw new IllegalArgumentException("Not a directory: " + dir.getAbsolutePath());
        }
        File[] files = dir.listFiles((d, name) -> name.endsWith(SUFFIX));
        if (files == null) {
            throw new IllegalArgumentException("Cannot list " + dir.getAbsolutePath());
        }
        Arrays.sort(files);
        return Arrays.asList(files);
    }

    /** @return the {@code zabbix_export} map of a template file */
    static Map<?, ?> load(File file) throws Exception {
        InputStream is = new FileInputStream(file);
        try {
            Object doc = new Yaml(new SafeConstructor(new LoaderOptions())).load(is);
            Object export = doc instanceof Map ? ((Map<?, ?>) doc).get("zabbix_export") : null;
            if (!(export instanceof Map)) {
                throw new IllegalArgumentException("no zabbix_export map");
            }
            return (Map<?, ?>) export;
        } finally {
            is.close();
        }
    }

    /** @return the templates of a {@code zabbix_export} map */
    static List<Map<?, ?>> templates(Map<?, ?> export) {
        return maps(export.get("templates"));
    }

    /** @return items, discovery rules and their item prototypes of a template, in document order */
    static List<Entity> entities(Map<?, ?> template) {
        List<Entity> ret = new ArrayList<Entity>();
        for (Map<?, ?> item : maps(template.get("items"))) {
            ret.add(new Entity(item));
        }
        for (Map<?, ?> rule : maps(template.get("discovery_rules"))) {
            ret.add(new Entity(rule));
            for (Map<?, ?> proto : maps(rule.get("item_prototypes"))) {
                ret.add(new Entity(proto));
            }
        }
        return ret;
    }

    /** @return the keys of the agent entities of a template */
    static Set<String> agentKeys(Map<?, ?> template) {
        Set<String> ret = new LinkedHashSet<String>();
        for (Entity e : entities(template)) {
            if (e.agent()) {
                ret.add(e.key);
            }
        }
        return ret;
    }

    private static void checkFile(File file, ZabbixKeyRegistry keys, Set<String> uuids, List<Failure> failures) {
        String path = file.getName();
        Map<?, ?> export;
        try {
            export = load(file);
        } catch (Exception e) {
            failures.add(new Failure(path, "-", "-", "not parseable: " + e));
            return;
        }
        String version = text(export.get("version"));
        if (!"7.0".equals(version)) {
            failures.add(new Failure(path, "-", "-", "version " + version + ", expected 7.0"));
        }
        for (Map<?, ?> group : maps(export.get("template_groups"))) {
            String uuid = text(group.get("uuid"));
            if (!UUID.matcher(uuid).matches()) {
                failures.add(new Failure(path, "-", text(group.get("name")), "bad uuid " + uuid));
            }
        }

        String owner = path.substring(0, path.length() - SUFFIX.length());
        owner = owner.startsWith(PREFIX) ? owner.substring(PREFIX.length()) : owner;
        List<Map<?, ?>> templates = templates(export);
        List<String> names = new ArrayList<String>();
        for (Map<?, ?> t : templates) {
            names.add(text(t.get("template")));
        }
        boolean paired = names.size() == 2 && names.get(0).startsWith("Zorka ")
            && names.get(1).equals(names.get(0) + " active")
            && path.equals(PREFIX + names.get(0).substring("Zorka ".length()).replace('.', '_') + SUFFIX);
        if (!paired) {
            failures.add(new Failure(path, "-", "-", "expected templates \"Zorka " + owner + "\" and \"Zorka " + owner
                + " active\", found " + names));
        }

        int agentEntities = 0;
        for (Map<?, ?> t : templates) {
            String name = text(t.get("template"));
            boolean active = name.endsWith(" active");
            checkUuid(path, name, "-", t, uuids, failures);
            for (Entity e : entities(t)) {
                checkUuid(path, name, e.key, e.map, uuids, failures);
                for (Map<?, ?> trigger : maps(e.map.get("triggers"))) {
                    checkUuid(path, name, text(trigger.get("name")), trigger, uuids, failures);
                }
                for (Map<?, ?> trigger : maps(e.map.get("trigger_prototypes"))) {
                    checkUuid(path, name, text(trigger.get("name")), trigger, uuids, failures);
                }
                if (!e.agent()) {
                    continue;
                }
                agentEntities++;
                String reason = resolve(e.key, keys);
                if (reason != null) {
                    failures.add(new Failure(path, name, e.key, reason));
                }
                if (paired && active && PASSIVE.equals(e.type)) {
                    failures.add(new Failure(path, name, e.key, PASSIVE + " in the active template"));
                } else if (paired && !active && ACTIVE.equals(e.type)) {
                    failures.add(new Failure(path, name, e.key, ACTIVE + " in the passive template"));
                }
            }
        }
        for (Map<?, ?> trigger : maps(export.get("triggers"))) {
            checkUuid(path, "-", text(trigger.get("name")), trigger, uuids, failures);
        }

        if (paired) {
            Map<?, ?> passive = templates.get(0);
            Map<?, ?> active = templates.get(1);
            missing(path, passive, active, failures);
            missing(path, active, passive, failures);
        }
        if (agentEntities == 0) {
            failures.add(new Failure(path, "-", "-", "no agent items"));
        }
    }

    private static void missing(String path, Map<?, ?> t, Map<?, ?> other, List<Failure> failures) {
        Set<String> keys = agentKeys(t);
        keys.removeAll(agentKeys(other));
        for (String key : keys) {
            failures.add(new Failure(path, text(t.get("template")), key, "not in " + text(other.get("template"))));
        }
    }

    private static void checkUuid(String path, String template, String key, Map<?, ?> entity, Set<String> uuids,
                                  List<Failure> failures) {
        String uuid = text(entity.get("uuid"));
        if (!UUID.matcher(uuid).matches()) {
            failures.add(new Failure(path, template, key, "bad uuid " + uuid));
        } else if (!uuids.add(uuid)) {
            failures.add(new Failure(path, template, key, "duplicate uuid " + uuid));
        }
    }

    private static List<Map<?, ?>> maps(Object list) {
        if (!(list instanceof List)) {
            return Collections.emptyList();
        }
        List<Map<?, ?>> ret = new ArrayList<Map<?, ?>>();
        for (Object o : (List<?>) list) {
            if (o instanceof Map) {
                ret.add((Map<?, ?>) o);
            }
        }
        return ret;
    }

    private static String text(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    /** @return why the key does not resolve, or null */
    static String resolve(String key, ZabbixKeyRegistry keys) {
        try {
            ZabbixKeyQuery q = ZabbixKeyQuery.parse(key, null);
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
