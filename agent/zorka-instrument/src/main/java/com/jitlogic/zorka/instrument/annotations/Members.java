package com.jitlogic.zorka.instrument.annotations;

import com.jitlogic.zorka.api.AnnotationData;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * One annotation of the library {@code zorka-annotations}, with the defaults of the members that the class file does
 * not have. Values of the wrong type (a class compiled with another version of the library) throw a
 * {@code RuntimeException}, which becomes the warning of that annotation. Immutable.
 */
final class Members {

    static final String PACKAGE = "com.jitlogic.zorka.annotations";

    /** Copy of the library's defaults: annotation to member to value, as {@link AnnotationData#values} gives them. */
    static final Map<String, Map<String, Object>> DEFAULTS = defaults();

    /** End of the name of a container of repeated annotations. */
    private static final String CONTAINER = "$List";

    private final String type;
    private final Map<String, Object> values;
    private final Map<String, Object> defaults;

    private Members(String type, Map<String, Object> values, Map<String, Object> defaults) {
        this.type = type;
        this.values = values;
        this.defaults = defaults;
    }

    private static Map<String, Map<String, Object>> defaults() {
        List<Object> none = Collections.emptyList();
        Map<String, Map<String, Object>> ret = new HashMap<String, Map<String, Object>>();
        ret.put("Trace", map("type", "app", "minDurationMs", -1L, "when", ""));
        ret.put("TracePoint", map());
        ret.put("Attr", map("expr", "", "to", Collections.singletonList("TRACE"), "allow", none));
        ret.put("Timed", map("family", "", "labels", none, "on", "ANY", "when", ""));
        ret.put("Counter", map("add", "1", "unit", "1", "family", "", "labels", none, "on", "ANY", "when", ""));
        ret.put("Gauge", map("sample", "${result}", "unit", "1", "family", "", "labels", none, "on", "ANY", "when", ""));
        ret.put("Label", map("allow", none));
        ret.put("Failure", map("when", "", "type", "", "ignore", none));
        return Collections.unmodifiableMap(ret);
    }

    private static Map<String, Object> map(Object... namesAndValues) {
        Map<String, Object> ret = new HashMap<String, Object>();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            ret.put((String) namesAndValues[i], namesAndValues[i + 1]);
        }
        return Collections.unmodifiableMap(ret);
    }

    /** The annotations of the library, repeated ones one by one in the order of the source; others are left out. */
    static List<Members> of(List<AnnotationData> annotations) {
        List<Members> ret = new ArrayList<Members>();
        for (AnnotationData data : annotations) {
            String name = data.type().startsWith(PACKAGE + ".") ? data.type().substring(PACKAGE.length() + 1) : "";
            if (name.endsWith(CONTAINER)) {
                ret.addAll(nested(data.values().get("value")));
            } else if (DEFAULTS.containsKey(name)) {
                ret.add(new Members(name, data.values(), DEFAULTS.get(name)));
            }
        }
        return ret;
    }

    private static List<Members> nested(Object list) {
        List<AnnotationData> ret = new ArrayList<AnnotationData>();
        for (Object item : (List<?>) list) {
            ret.add((AnnotationData) item);
        }
        return of(ret);
    }

    /** Simple name of the annotation, for example {@code Attr}. */
    String type() {
        return type;
    }

    private Object value(String member) {
        Object value = values.get(member);
        if (value == null) {
            value = defaults.get(member);
        }
        if (value == null) {
            throw new IllegalArgumentException("member '" + member + "' is missing");
        }
        return value;
    }

    /** A text, or the name of an enum constant. */
    String text(String member) {
        return (String) value(member);
    }

    long number(String member) {
        return (Long) value(member);
    }

    /** Texts, or names of enum constants or classes. */
    List<String> texts(String member) {
        return Arrays.asList(((List<?>) value(member)).toArray(new String[0]));
    }

    /** Nested annotations. */
    List<Members> annotations(String member) {
        return nested(value(member));
    }

    /** The annotation with its first text, as it is in the source, for a warning. */
    @Override
    public String toString() {
        Object text = values.get("value");
        if (text instanceof String) {
            return "@" + type + "(\"" + text + "\")";
        }
        text = values.get("when");
        return text instanceof String ? "@" + type + "(when = \"" + text + "\")" : "@" + type;
    }
}
