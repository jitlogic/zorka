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

package com.jitlogic.zorka.instrument.db;

import java.util.Locale;

/**
 * Connection data of a JDBC or R2DBC URL: {@code server.address}, {@code server.port} and {@code db.namespace}. Pure
 * string code: it never throws, loads no class and keeps neither user info nor any property of the URL. What it does
 * not understand gives nulls. Forms: {@code jdbc:<sub>[:<sub2>]://host[:port][/db]} (also with a list of hosts, the
 * first is taken), SQL Server {@code ;databaseName=}, Oracle {@code @host:port:SID}, {@code @//host:port/service},
 * {@code @host:port/service} and {@code @(DESCRIPTION=...)}, H2 {@code mem:}, {@code file:}, a plain path and
 * {@code tcp://}, SQLite and Derby files and {@code memory:}, HSQLDB {@code mem:}, {@code file:}, {@code res:} and
 * {@code hsql://}, Firebird {@code //host:port/path}, {@code host/port:path} and embedded, Informix with colon
 * properties, SAP HANA {@code ?databaseName=}; R2DBC {@code r2dbc:<driver>[:<protocol>]://[user:pw@]host[:port][/db][?...]}, H2
 * {@code r2dbc:h2:mem:///name} and {@code r2dbc:h2:file//path}. Wrapper prefixes ({@link DbSystems#body}) are skipped.
 */
public final class JdbcUrl {

    private static final int MAX_URL = 4096;
    private static final int MAX_NAMESPACE = 256;
    private static final JdbcUrl NONE = new JdbcUrl(null, null, null);
    private static final String[] H2_KINDS = {"mem:", "file:", "zip:", "nio:", "niomapped:", "async:", "split:"};
    private static final String[] HSQLDB_FILES = {"file:", "res:"};
    private static final String[] DERBY_KINDS = {"memory:", "directory:", "classpath:", "jar:"};
    private static final String[] FIREBIRD_REMOTE = {"native:", "java:"};
    private static final String[] FIREBIRD_EMBEDDED = {"embedded:", "local:"};

    private final String serverAddress;
    private final Integer serverPort;
    private final String namespace;

    private JdbcUrl(String serverAddress, Integer serverPort, String namespace) {
        this.serverAddress = serverAddress;
        this.serverPort = serverPort;
        this.namespace = namespace;
    }

    /** @return host name or address of the server; null when the URL has none or is not understood */
    public String serverAddress() {
        return serverAddress;
    }

    /** @return port of the server when the URL says it; null otherwise (no default is filled in) */
    public Integer serverPort() {
        return serverPort;
    }

    /** @return database name, service, SID or H2 name/path; null when the URL has none or is not understood */
    public String namespace() {
        return namespace;
    }

    /**
     * Parses a JDBC URL.
     *
     * @param url JDBC URL, may be null or garbage
     * @return the connection data; never null, every part null when nothing is understood
     */
    public static JdbcUrl parse(String url) {
        try {
            JdbcUrl parsed = doParse(url);
            return parsed != null ? parsed : NONE;
        } catch (RuntimeException e) {
            return NONE;
        }
    }

    private static JdbcUrl doParse(String url) {
        if (url == null || url.length() > MAX_URL) {
            return NONE;
        }
        String s = url.trim();
        int b = DbSystems.body(s, DbSystems.JDBC);
        if (b >= 0) {
            return jdbc(s.substring(b));
        }
        b = DbSystems.body(s, DbSystems.R2DBC);
        return b >= 0 ? r2dbc(s.substring(b)) : NONE;
    }

    private static JdbcUrl jdbc(String rest) {
        String lower = rest.toLowerCase(Locale.ROOT);
        if (lower.startsWith("oracle:")) {
            return oracle(rest.substring(7));
        } else if (lower.startsWith("h2:")) {
            return h2(rest.substring(3));
        } else if (lower.startsWith("sqlite:")) {
            return new JdbcUrl(null, null, pathName(after(cutProps(rest.substring(7)), "file:")));
        } else if (lower.startsWith("hsqldb:")) {
            return hsqldb(rest);
        } else if (lower.startsWith("derby:")) {
            return derby(rest.substring(6));
        } else if (lower.startsWith("firebirdsql:")) {
            return firebird(rest.substring(12));
        } else if (lower.startsWith("firebird:")) {
            return firebird(rest.substring(9));
        }
        return generic(rest, lower.startsWith("db2:") || lower.startsWith("informix-sqli:"));
    }

    /** {@code hsqldb:mem:name}, {@code file:path}, {@code res:path}, a plain path, or {@code hsql://host[:port][/alias]}. */
    private static JdbcUrl hsqldb(String rest) {
        String db = cutProps(rest.substring(7));
        String mem = after(db, "mem:");
        if (mem.length() != db.length()) {
            return new JdbcUrl(null, null, name(mem));
        }
        String path = after(db, HSQLDB_FILES);
        return path.length() == db.length() && db.contains("://") ? generic(rest, false)
            : new JdbcUrl(null, null, pathName(path));
    }

    /** {@code memory:name}, {@code [directory:]path} or {@code //host[:port]/db}, properties after a semicolon. */
    private static JdbcUrl derby(String rest) {
        if (rest.startsWith("//")) {
            JdbcUrl u = authorityForm(rest.substring(2), false);
            return new JdbcUrl(u.serverAddress, u.serverPort, pathName(after(u.namespace, DERBY_KINDS)));
        }
        return new JdbcUrl(null, null, pathName(after(cutProps(rest), DERBY_KINDS)));
    }

    /** {@code //host[:port]/path}, {@code host[/port]:path}, or a path or alias alone (embedded). */
    private static JdbcUrl firebird(String rest) {
        String embedded = after(rest, FIREBIRD_EMBEDDED);
        if (embedded.length() != rest.length()) {
            return new JdbcUrl(null, null, pathName(cutProps(embedded)));
        }
        String db = after(rest, FIREBIRD_REMOTE);
        if (db.startsWith("//")) {
            JdbcUrl u = authorityForm(db.substring(2), false);
            return new JdbcUrl(u.serverAddress, u.serverPort, pathName(u.namespace));
        }
        db = cutProps(db);
        if (db.indexOf('@') >= 0) {
            return NONE; // no user info in this form: whatever it is, it may hold a password
        }
        int colon = db.indexOf(':', db.startsWith("[") ? db.indexOf(']') + 1 : 0);
        if (colon < 0 || colon == 1 || db.startsWith("/")) {
            return new JdbcUrl(null, null, pathName(db)); // no host; one letter before the colon is a drive
        }
        String host = db.substring(0, colon);
        int slash = host.indexOf('/');
        String[] hp = hostPort(slash < 0 ? host : host.substring(0, slash) + ":" + host.substring(slash + 1));
        return hp == null || hp[0] == null ? NONE
            : new JdbcUrl(hp[0], port(hp[1]), pathName(db.substring(colon + 1)));
    }

    /** @return {@code s} without the first of the prefixes it starts with (any case); null for null */
    private static String after(String s, String... prefixes) {
        if (s != null) {
            for (String p : prefixes) {
                if (s.regionMatches(true, 0, p, 0, p.length())) {
                    return s.substring(p.length());
                }
            }
        }
        return s;
    }

    /** @return the last element of a file path, without its extension; null when there is none */
    private static String pathName(String path) {
        if (path == null) {
            return null;
        }
        String s = path.trim();
        s = s.substring(Math.max(s.lastIndexOf('/'), s.lastIndexOf('\\')) + 1);
        int dot = s.lastIndexOf('.');
        return name(dot > 0 ? s.substring(0, dot) : s);
    }

    /** {@code <sub>[:<sub2>]://authority...}: the subprotocol part ends with a colon right before the slashes. */
    private static JdbcUrl generic(String rest, boolean colonProps) {
        int slashes = rest.indexOf("//");
        if (slashes < 2 || rest.charAt(slashes - 1) != ':' || !subprotocol(rest, slashes - 1)) {
            return NONE;
        }
        return authorityForm(rest.substring(slashes + 2), colonProps);
    }

    /**
     * {@code <driver>[:<protocol>]://[user:pw@]host[:port][/db][?...]}, H2 {@code h2:mem:///name} and
     * {@code h2:file//path}.
     */
    private static JdbcUrl r2dbc(String rest) {
        String lower = rest.toLowerCase(Locale.ROOT);
        if (lower.startsWith("h2:mem:")) {
            return new JdbcUrl(null, null, name(r2dbcPath(rest.substring(7))));
        } else if (lower.startsWith("h2:file:") || lower.startsWith("h2:file/")) {
            String path = rest.substring(lower.startsWith("h2:file:") ? 8 : 7);
            if (path.startsWith("//")) {
                path = path.substring(2);
            }
            return new JdbcUrl(null, null, name(cutProps(path)));
        }
        return generic(rest, false);
    }

    /** {@code ///name} of {@code h2:mem:}: the slashes and options dropped. */
    private static String r2dbcPath(String s) {
        return trimSlashes(cutProps(s));
    }

    private static String cutProps(String s) {
        int cut = firstOf(s, "?;");
        return cut < 0 ? s : s.substring(0, cut);
    }

    private static boolean subprotocol(String s, int end) {
        for (int i = 0; i < end; i++) {
            char c = s.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == ':' || c == '.'
                || c == '_' || c == '-' || c == '+')) {
                return false;
            }
        }
        return true;
    }

    /** {@code [user[:pw]@]host[:port][,host...][/name][;props|?props]}, the part after {@code //}. */
    private static JdbcUrl authorityForm(String after, boolean colonProps) {
        after = dropUserInfo(after);
        int cut = firstOf(after, "?;");
        String head = cut < 0 ? after : after.substring(0, cut);
        String props = cut < 0 ? "" : after.substring(cut + 1);
        int slash = head.indexOf('/');
        String authority = slash < 0 ? head : head.substring(0, slash);
        String path = slash < 0 ? "" : head.substring(slash + 1);
        if (colonProps) {
            int colon = path.indexOf(':');
            path = colon < 0 ? path : path.substring(0, colon);
        }
        String[] hp = hostPort(authority);
        if (hp == null || hp[0] == null) {
            return NONE;
        }
        String ns = name(trimSlashes(path));
        if (ns == null) {
            ns = name(property(props, "databaseName"));
        }
        return new JdbcUrl(hp[0], port(hp[1]), ns);
    }

    /**
     * Drops the user info: everything up to the last {@code @} before the first {@code ?} or {@code =} (a property
     * value may contain an {@code @}), whatever reserved characters an unescaped password holds.
     */
    private static String dropUserInfo(String after) {
        int end = firstOf(after, "?=");
        int at = (end < 0 ? after : after.substring(0, end)).lastIndexOf('@');
        return at < 0 ? after : after.substring(at + 1);
    }

    private static JdbcUrl oracle(String rest) {
        int paren = rest.indexOf('(');
        int at = paren >= 0 ? rest.lastIndexOf('@', paren) : -1;
        if (at < 0) {
            at = rest.lastIndexOf('@');
        }
        if (at < 0) {
            return NONE;
        }
        String tail = rest.substring(at + 1).trim();
        if (tail.startsWith("(")) {
            return oracleDescription(tail);
        }
        boolean easyConnect = tail.startsWith("//");
        if (easyConnect) {
            tail = tail.substring(2);
        }
        if (tail.contains("://")) {
            return NONE;
        }
        int cut = firstOf(tail, "?;");
        if (cut >= 0) {
            tail = tail.substring(0, cut);
        }
        if (!easyConnect && tail.indexOf(':') < 0 && tail.indexOf('/') < 0) {
            return NONE; // a TNS alias is a logical name, not a host
        }
        String hostPart = tail;
        String ns = null;
        int slash = tail.indexOf('/');
        if (slash >= 0) {
            hostPart = tail.substring(0, slash);
            ns = tail.substring(slash + 1);
        } else if (tail.indexOf(':') != tail.lastIndexOf(':')) {
            int second = tail.indexOf(':', tail.indexOf(':') + 1);
            hostPart = tail.substring(0, second);
            ns = tail.substring(second + 1);
        }
        String[] hp = hostPort(hostPart);
        if (hp == null || hp[0] == null) {
            return NONE;
        }
        return new JdbcUrl(hp[0], port(hp[1]), name(ns));
    }

    private static JdbcUrl oracleDescription(String d) {
        String lower = d.toLowerCase(Locale.ROOT);
        String host = descriptor(d, lower, "host");
        String port = descriptor(d, lower, "port");
        String ns = descriptor(d, lower, "service_name");
        if (ns == null) {
            ns = descriptor(d, lower, "sid");
        }
        String[] hp = host == null ? new String[]{null, null} : hostPort(host);
        if (hp == null) {
            return NONE;
        }
        if (port != null && port(port) == null) {
            return NONE;
        }
        return new JdbcUrl(hp[0], port(port), name(ns));
    }

    /** @return value of the first {@code (key=value)} of an Oracle descriptor, or null */
    private static String descriptor(String d, String lower, String key) {
        int i = lower.indexOf("(" + key + "=");
        if (i < 0) {
            return null;
        }
        int start = i + key.length() + 2;
        int end = d.indexOf(')', start);
        if (end < 0) {
            return null;
        }
        String v = d.substring(start, end).trim();
        return v.isEmpty() ? null : v;
    }

    private static JdbcUrl h2(String rest) {
        String lower = rest.toLowerCase(Locale.ROOT);
        if (lower.startsWith("tcp:") || lower.startsWith("ssl:")) {
            int slashes = rest.indexOf("//");
            return slashes < 0 ? NONE : authorityForm(rest.substring(slashes + 2), false);
        }
        int semicolon = rest.indexOf(';');
        String path = (semicolon < 0 ? rest : rest.substring(0, semicolon)).trim();
        String lowerPath = path.toLowerCase(Locale.ROOT);
        for (String kind : H2_KINDS) {
            if (lowerPath.startsWith(kind)) {
                path = path.substring(kind.length());
                break;
            }
        }
        return new JdbcUrl(null, null, name(path));
    }

    /** @return {host, port} (port may be null, the host is null for an empty one), or null when invalid */
    private static String[] hostPort(String hostPort) {
        String s = hostPort;
        int comma = s.indexOf(',');
        if (comma >= 0) {
            s = s.substring(0, comma);
        }
        s = s.trim();
        String host;
        String port = null;
        if (s.startsWith("[")) {
            int close = s.indexOf(']');
            if (close < 0) {
                return null;
            }
            host = s.substring(1, close);
            String rest = s.substring(close + 1);
            if (!rest.isEmpty()) {
                if (rest.charAt(0) != ':') {
                    return null;
                }
                port = rest.substring(1);
            }
            if (!validIpv6(host)) {
                return null;
            }
        } else {
            int colon = s.indexOf(':');
            if (colon >= 0) {
                if (s.indexOf(':', colon + 1) >= 0) {
                    return null;
                }
                host = s.substring(0, colon);
                port = s.substring(colon + 1);
            } else {
                host = s;
            }
            int backslash = host.indexOf('\\');
            if (backslash >= 0) {
                host = host.substring(0, backslash);
            }
            if (!validHost(host)) {
                return null;
            }
        }
        if (port != null && port(port) == null) {
            return null;
        }
        return new String[]{host.isEmpty() ? null : host, port};
    }

    private static boolean validHost(String host) {
        if (host.length() > 255) {
            return false;
        }
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '.' || c == '-'
                || c == '_')) {
                return false;
            }
        }
        return true;
    }

    private static boolean validIpv6(String host) {
        if (host.isEmpty() || host.length() > 64) {
            return false;
        }
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            if (!(c >= 'a' && c <= 'f' || c >= 'A' && c <= 'F' || c >= '0' && c <= '9' || c == ':' || c == '.')) {
                return false;
            }
        }
        return true;
    }

    /** @return the port, or null when {@code s} is null or not a port number */
    private static Integer port(String s) {
        if (s == null || s.isEmpty() || s.length() > 5) {
            return null;
        }
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return null;
            }
            n = n * 10 + (c - '0');
        }
        return n >= 1 && n <= 65535 ? Integer.valueOf(n) : null;
    }

    private static String trimSlashes(String s) {
        int b = 0;
        int e = s.length();
        while (b < e && s.charAt(b) == '/') {
            b++;
        }
        while (e > b && s.charAt(e - 1) == '/') {
            e--;
        }
        return s.substring(b, e);
    }

    /** @return the trimmed name, or null when empty, too long or holding control characters */
    private static String name(String s) {
        if (s == null) {
            return null;
        }
        String n = s.trim();
        if (n.startsWith("{") && n.endsWith("}") && n.length() > 1) {
            n = n.substring(1, n.length() - 1).trim();
        }
        if (n.isEmpty() || n.length() > MAX_NAMESPACE) {
            return null;
        }
        for (int i = 0; i < n.length(); i++) {
            if (n.charAt(i) < ' ') {
                return null;
            }
        }
        return n;
    }

    /** @return value of the property {@code key} (case-insensitive) in {@code a=b;c=d} or {@code a=b&c=d}, or null */
    private static String property(String props, String key) {
        int start = 0;
        while (start <= props.length()) {
            int end = firstOf(props, ";&", start);
            String item = end < 0 ? props.substring(start) : props.substring(start, end);
            int eq = item.indexOf('=');
            if (eq > 0 && item.substring(0, eq).trim().equalsIgnoreCase(key)) {
                return item.substring(eq + 1);
            }
            if (end < 0) {
                break;
            }
            start = end + 1;
        }
        return null;
    }

    private static int firstOf(String s, String chars) {
        return firstOf(s, chars, 0);
    }

    private static int firstOf(String s, String chars, int from) {
        for (int i = from; i < s.length(); i++) {
            if (chars.indexOf(s.charAt(i)) >= 0) {
                return i;
            }
        }
        return -1;
    }
}
