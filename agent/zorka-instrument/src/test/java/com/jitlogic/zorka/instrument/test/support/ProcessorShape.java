package com.jitlogic.zorka.instrument.test.support;

import com.jitlogic.zorka.api.AttrCopy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.util.RecordTemplate;
import com.jitlogic.zorka.core.spy.SpyMatcher;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Renders a {@link SpyProcessor} as one comparable string, stable between agents and runs: {@code
 * SimpleClassName{field=value, ...}} for a core processor (and for the {@link AttrCopy} it holds), {@code custom}
 * for a closure, a lambda or a processor of the instrument module.
 */
public final class ProcessorShape {

    /** Simple class name to names of the {@code int} fields holding a symbol id; {@code f#keys}: the keys of map {@code f}. */
    static final Map<String, Set<String>> SYMBOL_ID_FIELDS = new HashMap<String, Set<String>>();

    static {
        SYMBOL_ID_FIELDS.put("TraceAttrProcessor", set("traceId", "attrs#keys"));
        SYMBOL_ID_FIELDS.put("TraceCheckerProcessor", set("traceId"));
        SYMBOL_ID_FIELDS.put("TraceFlagsProcessor", set("traceId"));
        SYMBOL_ID_FIELDS.put("TraceBeginProcessor", set("componentAttr", "threadIdAttr", "threadNameAttr"));
    }

    /**
     * Simple class name to names of the fields that hold what another field of the processor already shows, resolved when
     * it is built (a symbol id of a name, a map's entries as arrays) or kept from its calls; left out.
     */
    static final Map<String, Set<String>> DERIVED_FIELDS = new HashMap<String, Set<String>>();

    static {
        DERIVED_FIELDS.put("TraceBeginProcessor", set("traceNameId"));
        DERIVED_FIELDS.put("AsyncAttrProcessor", set("attrId"));
        DERIVED_FIELDS.put("AsyncGetProcessor", set("attrId"));
        DERIVED_FIELDS.put("TraceAttrProcessor", set("attrIds", "attrSources"));
        DERIVED_FIELDS.put("ProcAttrProcessor", set("keyAttrIds"));
    }

    /** Attribute names that differ between agents and runs; left out of attribute maps. */
    private static final Set<String> AGENT_ATTRS = set("process.pid", "host.name");

    private static final String UNRENDERABLE = new String("<unrenderable>");
    private static final String CYCLE = "<cycle>";

    private ProcessorShape() {
    }

    private static Set<String> set(String... items) {
        return new HashSet<String>(Arrays.asList(items));
    }

    /**
     * @param p       a processor of a spy definition
     * @param symbols the symbol registry of the agent that built it
     * @return its shape
     */
    public static String render(SpyProcessor p, SymbolRegistry symbols) {
        return renderObject(p, symbols, Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>()));
    }

    private static String renderObject(Object p, SymbolRegistry symbols, Set<Object> visiting) {
        Class<?> c = p.getClass();
        if (p instanceof SpyProcessor && isCustom(c)) {
            return "custom";
        }
        if (!visiting.add(p)) {
            return CYCLE;
        }
        try {
            Map<String, String> fields = new TreeMap<String, String>();
            for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
                Set<String> ids = SYMBOL_ID_FIELDS.get(k.getSimpleName());
                Set<String> derived = DERIVED_FIELDS.get(k.getSimpleName());
                for (Field f : k.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers()) || fields.containsKey(f.getName())
                            || derived != null && derived.contains(f.getName())) {
                        continue;
                    }
                    String v = renderField(p, f, ids, symbols, visiting);
                    if (v != UNRENDERABLE) {
                        fields.put(f.getName(), v);
                    }
                }
            }
            StringBuilder sb = new StringBuilder(c.getSimpleName()).append('{');
            boolean first = true;
            for (Map.Entry<String, String> e : fields.entrySet()) {
                if (!first) {
                    sb.append(", ");
                }
                first = false;
                sb.append(e.getKey()).append('=').append(e.getValue());
            }
            return sb.append('}').toString();
        } finally {
            visiting.remove(p);
        }
    }

    static boolean isCustom(Class<?> c) {
        return Proxy.isProxyClass(c) || c.isSynthetic() || c.getName().contains("$$Lambda")
            || c.getName().startsWith("com.jitlogic.zorka.instrument.");
    }

    private static String renderField(Object owner, Field f, Set<String> ids, SymbolRegistry symbols,
                                      Set<Object> visiting) {
        Object v;
        try {
            f.setAccessible(true);
            v = f.get(owner);
        } catch (Exception | LinkageError e) {
            return UNRENDERABLE;
        }
        if (v == null) {
            return renderedType(f.getType()) || f.getType() == Object.class ? "null" : UNRENDERABLE;
        }
        if (ids != null) {
            if (ids.contains(f.getName()) && v instanceof Integer) {
                return "\"" + symbols.symbolName((Integer) v) + "\"";
            }
            if (ids.contains(f.getName() + "#keys") && v instanceof Map) {
                return renderMap((Map<?, ?>) v, symbols, visiting, true);
            }
        }
        return render(v, symbols, visiting);
    }

    private static boolean renderedType(Class<?> t) {
        return t.isPrimitive() || t.isEnum() || t.isArray() || t == String.class || Number.class.isAssignableFrom(t)
            || t == Boolean.class || t == Character.class || t == Pattern.class || SpyMatcher.class.isAssignableFrom(t)
            || Collection.class.isAssignableFrom(t) || Map.class.isAssignableFrom(t)
            || SpyProcessor.class.isAssignableFrom(t) || AttrCopy.class.isAssignableFrom(t);
    }

    private static String render(Object v, SymbolRegistry symbols, Set<Object> visiting) {
        if (v == null) {
            return "null";
        }
        if (v instanceof String) {
            return "\"" + ((String) v).replace("\n", "\\n") + "\"";
        }
        if (v instanceof Long) {
            return v + "L";
        }
        if (v instanceof RecordTemplate) {
            return render(v.toString(), symbols, visiting);
        }
        if (v instanceof Number || v instanceof Boolean || v instanceof Character) {
            return String.valueOf(v);
        }
        if (v instanceof Enum) {
            return ((Enum<?>) v).name();
        }
        if (v instanceof Pattern) {
            return "/" + ((Pattern) v).pattern() + "/";
        }
        if (v instanceof SpyMatcher) {
            return v.toString();
        }
        if (v instanceof SpyProcessor || v instanceof AttrCopy) {
            return renderObject(v, symbols, visiting);
        }
        if (v.getClass().isArray()) {
            int n = Array.getLength(v);
            List<Object> items = new ArrayList<Object>(n);
            for (int i = 0; i < n; i++) {
                items.add(Array.get(v, i));
            }
            return renderItems(items, false, symbols, visiting);
        }
        if (v instanceof Map) {
            return renderMap((Map<?, ?>) v, symbols, visiting, false);
        }
        if (v instanceof Collection) {
            return renderItems((Collection<?>) v, v instanceof Set, symbols, visiting);
        }
        return UNRENDERABLE;
    }

    private static String renderItems(Collection<?> items, boolean sorted, SymbolRegistry symbols,
                                      Set<Object> visiting) {
        List<String> out = new ArrayList<String>();
        for (Object item : items) {
            String s = render(item, symbols, visiting);
            if (s == UNRENDERABLE) {
                return UNRENDERABLE;
            }
            out.add(s);
        }
        if (sorted) {
            Collections.sort(out);
        }
        return out.toString();
    }

    private static String renderMap(Map<?, ?> m, SymbolRegistry symbols, Set<Object> visiting, boolean idKeys) {
        Map<String, String> out = new TreeMap<String, String>();
        for (Map.Entry<?, ?> e : m.entrySet()) {
            String k;
            if (idKeys && e.getKey() instanceof Integer) {
                k = symbols.symbolName((Integer) e.getKey());
                if (AGENT_ATTRS.contains(k)) {
                    continue;
                }
                k = "\"" + k + "\"";
            } else {
                k = render(e.getKey(), symbols, visiting);
            }
            String v = render(e.getValue(), symbols, visiting);
            if (k == UNRENDERABLE || v == UNRENDERABLE) {
                return UNRENDERABLE;
            }
            out.put(k, v);
        }
        return out.toString();
    }
}
