/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Describes how name/value entries of an application object (parameter maps, headers, cookies, JMS properties) are
 * copied into trace attributes by {@link Tracer#copyAttrs}. Immutable: every wither returns a new instance.
 *
 * <p>The object is {@code get(rec.get(src), path...)} of {@link Dyn}; a {@code null} object copies nothing. Names
 * become attribute names as {@code String.valueOf(name)}; a value that is an array, {@code Iterable},
 * {@code Iterator} or {@code Enumeration} has many values, anything else has one, {@code null} values are skipped
 * and values become {@code String.valueOf(value)}. A {@code byte[]} is the exception: it is one value, rendered as
 * lower-case hex of its first 64 bytes, with {@code ...} appended when it is longer.</p>
 */
public final class AttrCopy {

    /** Where the entries are read from. */
    public enum Shape {
        /** A {@code Map}: key is the name, value is the value(s). */
        MAP,
        /** Elements of an iterable (a {@code Map}: its values) with {@code name} and {@code value} attributes. */
        PAIRS,
        /** An object with a names attribute and a values method taking the name. */
        NAMED
    }

    /** Which of the values of a name become attributes. */
    public enum Mode {
        /** {@code <prefix><name>} gets the first value ({@code ""} if there is none). */
        FIRST,
        /** {@code <prefix><name>.0} gets the first value. */
        FIRST_INDEXED,
        /** {@code <prefix><name>.<i>} gets every value. */
        ALL
    }

    private final Shape shape;
    private final String src;
    private final String[] path;
    private final String namesAttr;
    private final String valuesMethod;
    private final String prefix;
    private final List<String> includes;
    private final List<String> excludes;
    private final int maxLen;
    private final Mode mode;
    private final boolean ctxHeaders;
    private final String queryKey;
    private final boolean ignoreCase;
    private final boolean lowerCase;

    private AttrCopy(Shape shape, String src, String[] path, String namesAttr, String valuesMethod, String prefix,
                     List<String> includes, List<String> excludes, int maxLen, Mode mode, boolean ctxHeaders,
                     String queryKey, boolean ignoreCase, boolean lowerCase) {
        this.shape = shape;
        this.src = src;
        this.path = path;
        this.namesAttr = namesAttr;
        this.valuesMethod = valuesMethod;
        this.prefix = prefix;
        this.includes = includes;
        this.excludes = excludes;
        this.maxLen = maxLen;
        this.mode = mode;
        this.ctxHeaders = ctxHeaders;
        this.queryKey = queryKey;
        this.ignoreCase = ignoreCase;
        this.lowerCase = lowerCase;
    }

    private static AttrCopy create(Shape shape, String src, String[] path, String namesAttr, String valuesMethod) {
        if (src == null) {
            throw new IllegalArgumentException("AttrCopy: src is null");
        }
        String[] p = path != null ? path.clone() : new String[0];
        return new AttrCopy(shape, src, p, namesAttr, valuesMethod, "", Collections.<String>emptyList(),
                Collections.<String>emptyList(), 0, Mode.FIRST, false, null, false, false);
    }

    /**
     * Copies a map whose keys are names and whose values are a value or many values (a servlet parameter map).
     *
     * @param src  record field
     * @param path path from the field value to the map
     */
    public static AttrCopy map(String src, String... path) {
        return create(Shape.MAP, src, path, null, null);
    }

    /**
     * Copies elements (cookies, header objects) that have {@code name} and {@code value} attributes; names may
     * repeat. The elements are those of {@link Dyn#each}, or the values of a map.
     *
     * @param src  record field
     * @param path path from the field value to the elements
     */
    public static AttrCopy pairs(String src, String... path) {
        return create(Shape.PAIRS, src, path, null, null);
    }

    /**
     * Copies names read from an object and the values the object returns for each name (request headers, JMS
     * properties). The name object is passed to the values method as it is.
     *
     * @param names  attribute of the object that holds the names (an {@code Enumeration}, collection, ...)
     * @param values method of the object taking one name and returning its value(s)
     * @param src    record field
     * @param path   path from the field value to the object
     */
    public static AttrCopy named(String names, String values, String src, String... path) {
        if (names == null || values == null) {
            throw new IllegalArgumentException("AttrCopy: names or values is null");
        }
        return create(Shape.NAMED, src, path, names, values);
    }

    private AttrCopy with(String prefix, List<String> includes, List<String> excludes, int maxLen, Mode mode,
                          boolean ctxHeaders, String queryKey) {
        return new AttrCopy(shape, src, path, namesAttr, valuesMethod, prefix, includes, excludes, maxLen, mode,
                ctxHeaders, queryKey, ignoreCase, lowerCase);
    }

    private static List<String> copyOf(List<String> l) {
        return Collections.unmodifiableList(l != null ? new ArrayList<String>(l) : new ArrayList<String>());
    }

    /** Prepends {@code prefix} to attribute names (default: none). */
    public AttrCopy prefix(String prefix) {
        return with(prefix != null ? prefix : "", includes, excludes, maxLen, mode, ctxHeaders, queryKey);
    }

    /**
     * Copies only names matching one of {@code matchers}: a plain name or {@code ~regex}. Default: all. Names match
     * case-sensitively unless {@link #ignoreCase()} is set.
     */
    public AttrCopy include(List<String> matchers) {
        return with(prefix, copyOf(matchers), excludes, maxLen, mode, ctxHeaders, queryKey);
    }

    /**
     * Skips names matching one of {@code matchers}: a plain name or {@code ~regex}; wins over include. Names match
     * case-sensitively unless {@link #ignoreCase()} is set.
     */
    public AttrCopy exclude(List<String> matchers) {
        return with(prefix, includes, copyOf(matchers), maxLen, mode, ctxHeaders, queryKey);
    }

    /**
     * Include/exclude match names ignoring case, as HTTP header names do (plain names and {@code ~regex}; independent
     * of the default locale, regexes fold ASCII only). Default: names match case-sensitively.
     */
    public AttrCopy ignoreCase() {
        return new AttrCopy(shape, src, path, namesAttr, valuesMethod, prefix, includes, excludes, maxLen, mode,
                ctxHeaders, queryKey, true, lowerCase);
    }

    /**
     * Lower-cases copied names (with {@link java.util.Locale#ROOT}) after include/exclude matching, so that
     * {@code X-Foo} becomes {@code <prefix>x-foo}; HTTP header names are case-insensitive and OpenTelemetry names
     * their attributes in lower case. Default: names keep their case. Combine with {@link #ignoreCase()} to
     * filter case-insensitively.
     */
    public AttrCopy lowerCase() {
        return new AttrCopy(shape, src, path, namesAttr, valuesMethod, prefix, includes, excludes, maxLen, mode,
                ctxHeaders, queryKey, ignoreCase, true);
    }

    /** Truncates values to {@code maxLen} characters; 0 (default) is unlimited. */
    public AttrCopy maxLen(int maxLen) {
        if (maxLen < 0) {
            throw new IllegalArgumentException("AttrCopy: maxLen < 0");
        }
        return with(prefix, includes, excludes, maxLen, mode, ctxHeaders, queryKey);
    }

    /** Value mode (default): {@code <prefix><name>} is the first value, {@code ""} if there is none. */
    public AttrCopy first() {
        return with(prefix, includes, excludes, maxLen, Mode.FIRST, ctxHeaders, queryKey);
    }

    /** Value mode: {@code <prefix><name>.0} is the first value, as {@link Tracer#procHeader} does. */
    public AttrCopy firstIndexed() {
        return with(prefix, includes, excludes, maxLen, Mode.FIRST_INDEXED, ctxHeaders, queryKey);
    }

    /** Value mode: {@code <prefix><name>.<i>} is the i-th value, for every value. */
    public AttrCopy all() {
        return with(prefix, includes, excludes, maxLen, Mode.ALL, ctxHeaders, queryKey);
    }

    /**
     * Also puts names in {@link Tracer#CTX_HEADERS} or starting with {@link Tracer#DH_UBER_CTX}, lower-cased, with
     * their first value into the record, whatever the filters and {@code maxLen} say.
     */
    public AttrCopy ctxHeaders() {
        return with(prefix, includes, excludes, maxLen, mode, true, queryKey);
    }

    /**
     * Also puts {@code ?name=value&name2=value2} of the copied first values into the record as {@code recKey}
     * ({@code ""} when none are copied). Values are not URL-encoded.
     */
    public AttrCopy query(String recKey) {
        return with(prefix, includes, excludes, maxLen, mode, ctxHeaders, recKey);
    }

    // Getters, for the processor

    /** Source shape. */
    public Shape getShape() {
        return shape;
    }

    /** Record field of the source object. */
    public String getSrc() {
        return src;
    }

    /** Path from the record field value to the source object (a copy). */
    public String[] getPath() {
        return path.clone();
    }

    /** {@code named}: attribute that holds the names; {@code null} for other shapes. */
    public String getNamesAttr() {
        return namesAttr;
    }

    /** {@code named}: method that returns the values of a name; {@code null} for other shapes. */
    public String getValuesMethod() {
        return valuesMethod;
    }

    /** Attribute name prefix. */
    public String getPrefix() {
        return prefix;
    }

    /** Include matchers (unmodifiable). */
    public List<String> getIncludes() {
        return includes;
    }

    /** Exclude matchers (unmodifiable). */
    public List<String> getExcludes() {
        return excludes;
    }

    /** Maximum value length, 0 for unlimited. */
    public int getMaxLen() {
        return maxLen;
    }

    /** Value mode. */
    public Mode getMode() {
        return mode;
    }

    /** Whether context headers are copied to the record. */
    public boolean isCtxHeaders() {
        return ctxHeaders;
    }

    /** Record key of the query string, {@code null} when it is not produced. */
    public String getQueryKey() {
        return queryKey;
    }

    /** Whether include/exclude match names ignoring case. */
    public boolean isIgnoreCase() {
        return ignoreCase;
    }

    /** Whether copied names are lower-cased. */
    public boolean isLowerCase() {
        return lowerCase;
    }
}
