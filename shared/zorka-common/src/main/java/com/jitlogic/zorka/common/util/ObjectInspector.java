/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 *
 * ZORKA is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 *
 * ZORKA is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 *
 * You should have received a copy of the GNU General Public License along with
 * ZORKA. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.common.util;

import com.jitlogic.zorka.common.stats.ZorkaStats;
import com.jitlogic.zorka.common.util.JmxObject;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.management.*;
import javax.management.openmbean.CompositeData;
import javax.management.openmbean.TabularData;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.Writer;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * This utility class contains tools for introspection of various types of objects
 * and string substutution with fields of those objects.
 *
 * @author rafal.lewczuk@jitlogic.com
 */
public final class ObjectInspector {

    private static final Logger log = LoggerFactory.getLogger(ObjectInspector.class);

    /** Lookups of the static methods; warnings (inaccessible members) go to the log. */
    static final ReflectionCache CACHE = new ReflectionCache(new Consumer<String>() {
        @Override
        public void accept(String msg) {
            log.warn(msg);
        }
    });

    /**
     * Special attribute name that will extract stack trace from throwable objects.
     */
    public static final String STACK_TRACE_KEY = "printStackTrace";

    /**
     * Private constructor to block instantiation of utility class.
     */
    private ObjectInspector() {
    }

    /**
     * Gets a chain of attributes from an object. That is, gets first attribute from obj, then
     * gets second attribute from obtained object, then gets third attribute from second obtained object etc.
     *
     * @param obj  source object
     * @param keys chain of attribute names
     * @param <T>  result type
     * @return final result; null also for an attribute that a {@link CompositeData} does not have, when the chain has
     * passed a {@link TabularData} before it (such a row or column is just not there)
     */
    public static <T> T get(Object obj, Object... keys) {
        return get(CACHE, obj, keys);
    }

    /**
     * Same as {@link #get(Object, Object...)}, with member lookups cached in (and warnings sent through)
     * the given cache.
     */
    public static <T> T get(ReflectionCache cache, Object obj, Object... keys) {
        Object cur = obj;
        boolean table = false;

        for (Object key : keys) {
            table |= cur instanceof TabularData;
            try {
                cur = getAttr(cache, cur, key);
            } catch (IllegalArgumentException e) {   // InvalidKeyException included
                if (!table) {
                    throw e;
                }
                return (T) missing(cur, key, e);
            }
        }

        return (T) cur;
    }

    /**
     * Gets (logical) attribute from an object. Exact semantics may differ
     * depending on type of object. If object is an class, get() will look
     * in its static methods/fields. Instance metods or fields will be used
     * otherwise.
     *
     * @param obj object subjected
     * @param key attribute identified (name, index, etc. - depending on object type)
     * @return attribute value or null if no matching attribute has been found
     * @throws javax.management.openmbean.InvalidKeyException for a column a {@link CompositeData} does not have, and
     * for a key that does not fit the index of a {@link TabularData} (its parts, separated by commas, are strings)
     */
    public static Object getAttr(Object obj, Object key) {
        return getAttr(CACHE, obj, key);
    }

    /**
     * Same as {@link #getAttr(Object, Object)}, with member lookups cached in (and warnings sent through)
     * the given cache.
     */
    public static Object getAttr(ReflectionCache cache, Object obj, Object key) {
        if (obj == null) {
            return null;
        }

        // TODO refactoring of this method (badly) needed
        Class<?> clazz = obj.getClass();

        if (key instanceof String && key.toString().endsWith("()")) {
            // Explicit method call for attributes ending with '()'
            String name = key.toString();
            name = name.substring(0, name.length() - 2);
            return fetchViaMethod(obj, findGetter(cache, obj, name));
        }

        if (key instanceof String && key.toString().startsWith(".")) {
            // Explicit field accesses for attributes starting with '.'
            return fetchFieldVal(cache, obj, (String) key, false);
        }

        if (obj instanceof Throwable && STACK_TRACE_KEY.equals(key)) {
            try {
                Writer rslt = new StringWriter(512);
                ((Throwable) obj).printStackTrace(new PrintWriter(rslt));
                return rslt.toString();
            } catch (RuntimeException e) {
                return missing(obj, key, e);   // a throwable that cannot print itself has no stack trace to show
            }
        }

        if (obj instanceof TabularData) {
            // ahead of Map: the JDK's TabularDataSupport is both, and as a Map it takes only an Object[] key
            if (key == null) {
                return null;
            }
            Object[] keys = key instanceof Object[] ? (Object[]) key : key.toString().split(",", -1);
            if (keys.length == 0) {
                return null;   // an empty key names no row (the JDK table would throw NullPointerException)
            }
            return ((TabularData) obj).get(keys);
        } else if (obj instanceof Map<?, ?>) {
            try {
                return ((Map<?, ?>) obj).get(key);
            } catch (RuntimeException e) {
                return missing(obj, key, e);   // a map that cannot answer for this key has no such attribute
            }
        } else if (obj instanceof List<?>) {
            try {
                Integer idx = (Integer) ZorkaUtil.coerce(key, Integer.class);
                return idx != null ? ((List<?>) obj).get(idx) : null;
            } catch (RuntimeException e) {
                return missing(obj, key, e);   // not an index, or out of range
            }
        } else if (obj.getClass().isArray()) {
            try {
                return inspectArray(obj, key);
            } catch (RuntimeException e) {
                return missing(obj, key, e);   // not an index, or out of range
            }
        } else if (obj instanceof CompositeData) {
            return ((CompositeData) obj).get("" + key);
        } else if (obj instanceof ZorkaStats) {
            return ((ZorkaStats) obj).getStatistic(key.toString());
        } else if (cache.isJ2eeStats(obj.getClass())) {
            try {
                Method m = obj.getClass().getMethod("getStatistic", String.class);
                if (m != null) {
                    return m.invoke(obj, key);
                }
            } catch (Exception e) {
                return "Error invoking getStatistic('" + key + "'): " + e.getMessage();
            }
        } else if (obj instanceof JmxObject) {
            return ((JmxObject) obj).get(key);
        }

        if (key instanceof String) {
            String name = (String) key;

            if (name.isEmpty()) {
                return null;
            }

            ReflectionCache.Entry e = obj instanceof Class
                    ? cache.classProperty((Class<?>) obj, name)
                    : cache.property(obj.getClass(), name);
            Method method = e.usable() ? e.method() : null;

            if (method != null) {
                return fetchViaMethod(obj, method);
            }

            // not MISSING: the property has been reported, its field must not add a second warning
            return fetchFieldVal(cache, obj, name, e.reason() != ReflectionCache.Reason.MISSING);
        }

        return null;
    }

    /** The container could not answer for the key: the attribute is missing (null), the cause only goes to the debug log. */
    static Object missing(Object obj, Object key, RuntimeException e) {
        if (log.isDebugEnabled()) {
            try {
                log.debug("No attribute '" + key + "' of " + obj.getClass().getName() + ": " + e);
            } catch (RuntimeException ignored) {
                log.debug("No attribute of " + obj.getClass().getName() + " (unprintable key or error)");
            }
        }
        return null;
    }

    private static Object inspectArray(Object obj, Object key) {
        if (obj instanceof Object[]) {
            if ("length".equals(key)) {
                return ((Object[]) obj).length;
            }
            Integer idx = (Integer) ZorkaUtil.coerce(key, Integer.class);
            return idx != null ? ((Object[]) obj)[idx] : null;
        } else if (obj instanceof byte[]) {
            if ("length".equals(key)) {
                return ((byte[]) obj).length;
            }
            Integer idx = (Integer) ZorkaUtil.coerce(key, Integer.class);
            return idx != null ? ((byte[]) obj)[idx] : null;
        } else if (obj instanceof int[]) {
            if ("length".equals(key)) {
                return ((int[]) obj).length;
            }
            Integer idx = (Integer) ZorkaUtil.coerce(key, Integer.class);
            return idx != null ? ((int[]) obj)[idx] : null;
        } else if (obj instanceof long[]) {
            if ("length".equals(key)) {
                return ((long[]) obj).length;
            }
            Integer idx = (Integer) ZorkaUtil.coerce(key, Integer.class);
            return idx != null ? ((long[]) obj)[idx] : null;
        } else if (obj instanceof double[]) {
            if ("length".equals(key)) {
                return ((double[]) obj).length;
            }
            Integer idx = (Integer) ZorkaUtil.coerce(key, Integer.class);
            return idx != null ? ((double[]) obj)[idx] : null;
        } else if (obj instanceof float[]) {
            if ("length".equals(key)) {
                return ((float[]) obj).length;
            }
            Integer idx = (Integer) ZorkaUtil.coerce(key, Integer.class);
            return idx != null ? ((float[]) obj)[idx] : null;
        } else if (obj instanceof char[]) {
            if ("length".equals(key)) {
                return ((char[]) obj).length;
            }
            Integer idx = (Integer) ZorkaUtil.coerce(key, Integer.class);
            return idx != null ? ((char[]) obj)[idx] : null;
        } else if (obj instanceof short[]) {
            if ("length".equals(key)) {
                return ((short[]) obj).length;
            }
            Integer idx = (Integer) ZorkaUtil.coerce(key, Integer.class);
            return idx != null ? ((short[]) obj)[idx] : null;
        } else if (obj instanceof boolean[]) {
            if ("length".equals(key)) {
                return ((boolean[]) obj).length;
            }
            Integer idx = (Integer) ZorkaUtil.coerce(key, Integer.class);
            return idx != null ? ((boolean[]) obj)[idx] : null;
        }
        return null;
    }


    /**
     * Lists attributes of an object. Depending on object type,
     *
     * @param obj source object
     * @return list of attributes (can be used to obtain their values)
     */
    public static List<?> list(Object obj) {
        List<String> lst = new ArrayList<String>();
        if (obj == null) {
            return Collections.emptyList();
        } if (obj instanceof Map) {
            for (Object key : ((Map<?, ?>) obj).keySet()) {
                lst.add(key.toString());
            }
        } else if (obj instanceof List<?>) {
            int len = ((List) obj).size();
            List<Integer> ret = new ArrayList<Integer>(len + 2);
            for (int i = 0; i < len; i++) {
                ret.add(i);
            }
            return ret;
        } else if (obj.getClass().isArray()) {
            int len = Array.getLength(obj);
            List<Integer> ret = new ArrayList<Integer>(len + 2);
            for (int i = 0; i < len; i++) {
                ret.add(i);
            }
            return ret;
        } else if (obj instanceof CompositeData) {
            for (Object s : ((CompositeData) obj).getCompositeType().keySet()) {
                lst.add(s.toString());
            }
        } else if (obj instanceof TabularData) {
            for (Object k : ((TabularData) obj).keySet()) {
                lst.add(ZorkaUtil.join(",", (Collection<?>) k));
            }
        } else if (obj instanceof ZorkaStats) {
            lst = Arrays.asList(((ZorkaStats) obj).getStatisticNames());
        } else if (ZorkaUtil.instanceOf(obj.getClass(), "javax.management.j2ee.statistics.Stats")) {
            try {
                Method m = obj.getClass().getMethod("getStatisticNames");
                if (m != null) {
                    return Arrays.asList((Object[]) m.invoke(obj));
                }
            } catch (Exception e) {
                return new ArrayList<String>(1);
            }
        } else if (obj instanceof JmxObject) {
            try {
                MBeanInfo mbi = ((JmxObject) obj).getConn().getMBeanInfo(((JmxObject) obj).getName());
                for (MBeanAttributeInfo mba : mbi.getAttributes()) {
                    lst.add(mba.getName());
                }
            } catch (Exception e) {
                return new ArrayList<String>(1);
            }
        }

        Collections.sort(lst);

        return lst;
    }


    /**
     * Usable getter of the object's class, or (for Class receivers) of the class itself.
     * Misses are silent; inaccessible members have been reported by the cache.
     */
    private static Method findGetter(ReflectionCache cache, Object obj, String name) {
        ReflectionCache.Entry e = cache.getter(obj.getClass(), name);
        if (!e.usable() && obj instanceof Class) {
            e = cache.getter((Class<?>) obj, name);
        }
        return e.usable() ? e.method() : null;
    }


    /**
     * Fetches attribute value by calling getter method.
     *
     * @param obj    source object
     * @param method target method (method object), already accessible; null gives null
     * @return result of calling target method
     */
    static Object fetchViaMethod(Object obj, Method method) {
        if (method != null) {
            try {
                return method.invoke(Modifier.isStatic(method.getModifiers()) ? null : obj);
            } catch (Exception e) {
                log.debug("Method '" + method.getName() + "' invocation failed", e);
            }
        }
        return null;
    }


    /**
     * Fetches attribute value by accessing field directly.
     *
     * @param obj      source object
     * @param name     field name, or a key starting with "."
     * @param reported whether a warning about this read has been given, so that a failed lookup adds none
     * @return obtained value
     */
    private static Object fetchFieldVal(ReflectionCache cache, Object obj, String name, boolean reported) {
        try {
            ReflectionCache.Entry e = fieldEntry(cache, obj.getClass(), name, reported);
            if (!e.usable() && obj instanceof Class) {
                e = fieldEntry(cache, (Class<?>) obj, name, reported);
            }
            return e.usable() ? fetchViaField(obj, e.field()) : null;
        } catch (Exception e) {
            return null;
        }
    }


    /** Value of the field (already accessible); null when it cannot be read. */
    static Object fetchViaField(Object obj, Field field) {
        try {
            return field.get(obj);
        } catch (Exception e) {
            return null;
        }
    }


    private static ReflectionCache.Entry fieldEntry(ReflectionCache cache, Class<?> clazz, String name,
                                                    boolean reported) {
        if (name.startsWith(".")) {
            return cache.fieldByKey(clazz, name);   // a key, never of a property read: nothing reported yet
        }
        return reported ? cache.fieldOfReportedProperty(clazz, name) : cache.field(clazz, name);
    }


    /**
     * Lookf for field of given name.
     *
     * @param clazz class of inspected object
     * @param name  field name
     * @return field object of null if no such field exists
     */
    public static Field lookupField(Class<?> clazz, String name) {
        return CACHE.field(clazz, name).field();
    }


    /**
     * Looks for method identified with given name. It also recursively inspects all
     * interfaces that given class implements.
     *
     * @param clazz class of inspected object
     * @param name  method name
     * @return method object of null if no such method exists
     */
    public static Method lookupMethod(Class<?> clazz, String name) {
        return name != null ? CACHE.getter(clazz, name).method() : null;
    }

    /**
     * Queries mbean server for all objects matching given query string.
     *
     * @param conn  mbean server connection
     * @param query query string
     * @return set of object names (possibly empty set if no matching names have been found or error occured)
     */
    @SuppressWarnings("unchecked")
    public static Set<ObjectName> queryNames(MBeanServerConnection conn, String query) {
        try {
            ObjectName on = new ObjectName(query);
            return conn.queryNames(on, null);
        } catch (Exception e) {
            log.debug("Error performing '" + query + "' JMX query", e);
            return new HashSet<ObjectName>();
        }
    }


    /**
     * Regular expression for identifying substitution markers in strings. Used by substitute() methods.
     */
    public static final Pattern reVarSubstPattern = Pattern.compile("\\$\\{([^\\}]+)\\}");
    public static final Pattern reCfgSubstPattern = Pattern.compile("\\$\\{([@$&][^\\}]+)\\}");

    /**
     * Substitutes marked variables in a string with record fields. Variables are marked with
     * '${FIELD.attr1.attr2...}'. Fields are resolved directly from records passed as second
     * parameter, subsequent attribute chains are used to obtain subsequent values as in
     * ObjectInspector.get() method.
     *
     * @param input  input (template) string
     * @param record spy record to be substituted
     * @return string with substitutions filled with values from record
     */
    public static String substitute(String input, Map<String, Object> record) {
        Matcher m = reVarSubstPattern.matcher(input);
        StringBuffer sb = new StringBuffer();

        while (m.find()) {
            String expr = m.group(1), def = null;
            if (expr.contains(":")) {
                String[] s = expr.split(":", 2);
                expr = s[0];
                def = s[1];
            }
            Integer len = null;
            if (expr.contains("~")) {
                String[] s = expr.split("~");
                expr = s[0];
                len = Integer.parseInt(s[1]);
            }
            Object val = null;
            for (String exp : expr.split("\\|")) {
                String[] segs = exp.split("\\.");
                val = record.get(segs[0]);
                val = get(val, (Object[]) Arrays.copyOfRange(segs, 1, segs.length));
                if (val != null) break;
            }
            val = val != null ? val : def;
            String s = ZorkaUtil.castString(val);
            if (len != null && s.length() > len) {
                s = s.substring(0, len);
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(s));
        }

        m.appendTail(sb);

        return sb.toString();
    }


    /**
     * Substitutes marked variables in a string with property strings.
     *
     * @param input      input (template) string
     * @param config     zorka config
     * @return string with substitutions filled with values from record
     */
    public static String substitute(Pattern pattern, String input, ZorkaConfig config) {
        Matcher m = reVarSubstPattern.matcher(input);
        StringBuffer sb = new StringBuffer();

        while (m.find()) {
            String key = m.group(1), def = null;
            if (key.contains(":")) {
                String[] s = key.split(":", 2);
                key = s[0];
                def = s[1];
            }
            Integer len = null;
            if (key.contains("~")) {
                String[] s = key.split("~");
                key = s[0];
                len = Integer.parseInt(s[1]);
            }
            String val = null;
            for (String k : key.split("\\|")) {
                val = config.get(k);
                if (val != null) break;
            }
            if (val != null) {
                if (len != null && val.length() > len) {
                    val = val.substring(0, len);
                }
                m.appendReplacement(sb, Matcher.quoteReplacement(val));
            } else if (def != null) {
                m.appendReplacement(sb, Matcher.quoteReplacement(def));
            }
        }

        m.appendTail(sb);

        return sb.toString();
    }


    /**
     * Substitutes marked variables in a string with values from array. Variables are marked with
     * '${N.attr1.attr2...}'. Values are resolved directly from array passed as second
     * parameter, subsequent attribute chains are used to obtain subsequent values as in
     * ObjectInspector.get() method.
     *
     * @param input input (template) string
     * @param vals  array of values
     * @return string with substitutions filled with values from record
     */
    public static String substitute(String input, Object[] vals) {
        Matcher m = reVarSubstPattern.matcher(input);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String expr = m.group(1), def = null;
            if (expr.contains(":")) {
                String[] s = expr.split(":", 2);
                expr = s[0];
                def = s[1];
            }
            Integer len = null;
            if (expr.contains("~")) {
                String[] s = expr.split("~");
                expr = s[0];
                len = Integer.parseInt(s[1]);
            }
            Object val = null;
            for (String exp : expr.split("\\|")) {
                String[] segs = exp.split("\\.");
                val = vals[Integer.parseInt(segs[0])];
                val = get(val, (Object[]) Arrays.copyOfRange(segs, 1, segs.length));
                if (val != null) break;
            }
            val = val != null ? val : def;
            String s = ZorkaUtil.castString(val);
            if (len != null && s.length() > len) {
                s = s.substring(0, len);
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(s));
        }

        m.appendTail(sb);

        return sb.toString();
    }


    public static Object getField(Object obj, String fieldName) {
        if (obj != null) {
            ReflectionCache.Entry e = CACHE.field(obj instanceof Class ? (Class) obj : obj.getClass(), fieldName);

            if (!e.usable()) {
                return null;
            }

            try {
                return e.field().get(obj);
            } catch (IllegalAccessException ex) {
                CACHE.warnOnce(e, "Cannot read field " + fieldName + " of " + obj.getClass().getName() + ": " + ex);
            }
        }

        return null;
    }


    /**
     * Sets a field of an object (or a static field, if obj is a class), converting the value to the field type
     * when needed. Never throws: returns false and leaves the field unchanged when the field is missing or not
     * accessible, or the value cannot be converted to the field type (null for a primitive field included);
     * a failure on an existing field is reported through a warning (once per class and field).
     *
     * @return true if the field has been set
     */
    public static boolean setField(Object obj, String fieldName, Object value) {
        return setField(CACHE, obj, fieldName, value);
    }

    /**
     * Same as {@link #setField(Object, String, Object)}, with member lookups cached in (and warnings sent through)
     * the given cache.
     */
    public static boolean setField(ReflectionCache cache, Object obj, String fieldName, Object value) {
        if (obj != null) {
            ReflectionCache.Entry e = cache.field(obj instanceof Class ? (Class) obj : obj.getClass(), fieldName);

            if (!e.usable()) {
                return false;
            }

            Field field = e.field();
            Class<?> t = field.getType();

            try {
                Object v = t.isInstance(value) ? value : ZorkaUtil.coerce(value, t);
                if (v == null && (value != null || t.isPrimitive())) {
                    cache.warnOnce(e, "Cannot set field " + fieldName + " of " + obj.getClass().getName()
                            + ": cannot convert " + (value != null ? value.getClass().getName() : "null")
                            + " to " + t.getName());
                    return false;
                }
                field.set(obj, v);
                return true;
            } catch (IllegalAccessException | RuntimeException ex) {
                cache.warnOnce(e, "Cannot set field " + fieldName + " of " + obj.getClass().getName() + ": " + ex);
            }
        }

        return false;
    }

    public static <T> T instantiate(Class<T> clazz) {
        try {
            return clazz.newInstance();
        } catch (InstantiationException e) {
            return null;
        } catch (IllegalAccessException e) {
            return null;
        }
    }

//    private static <T> List<T> instantiateList(Class<T> clazz) {
//        Class<? extends T> listClazz = List.class.asSubclass()
//        //List<T>
//    }
}
