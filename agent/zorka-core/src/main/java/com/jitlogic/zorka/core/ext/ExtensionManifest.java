package com.jitlogic.zorka.core.ext;

import com.jitlogic.zorka.api.ApiVersion;

import java.io.File;
import java.io.IOException;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extension attributes of a jar manifest: {@code Zorka-Extension-Id}, {@code Zorka-Extension-Version},
 * {@code Zorka-Extension-Catalog} and {@code Zorka-Api-Version}, all required. A jar with a non-empty
 * {@code Class-Path} attribute or a {@code META-INF/INDEX.LIST} entry is refused: the class loader would follow either
 * to other jars that the Policy Check never sees (libraries are shaded into the Extension jar instead).
 */
public final class ExtensionManifest {

    public static final String ID = "Zorka-Extension-Id";
    public static final String VERSION = "Zorka-Extension-Version";
    public static final String CATALOG = "Zorka-Extension-Catalog";
    public static final String API_VERSION = "Zorka-Api-Version";

    private static final String INDEX_LIST = "META-INF/INDEX.LIST";

    private static final Pattern ID_RE = Pattern.compile("[a-z0-9][a-z0-9-]*");
    private static final Pattern CLASS_RE = Pattern.compile(
            "[\\p{javaJavaIdentifierStart}][\\p{javaJavaIdentifierPart}]*(\\.[\\p{javaJavaIdentifierStart}][\\p{javaJavaIdentifierPart}]*)*");
    private static final Pattern API_RE = Pattern.compile("(\\d+)\\.(\\d+)");

    private final File jar;
    private final String id;
    private final String version;
    private final String catalog;
    private final String apiVersion;
    private final String classPath;
    private final boolean jarIndex;

    ExtensionManifest(File jar, String id, String version, String catalog, String apiVersion) {
        this(jar, id, version, catalog, apiVersion, null, false);
    }

    ExtensionManifest(File jar, String id, String version, String catalog, String apiVersion, String classPath,
                      boolean jarIndex) {
        this.jar = jar;
        this.classPath = trim(classPath);
        this.jarIndex = jarIndex;
        this.id = trim(id);
        this.version = trim(version);
        this.catalog = trim(catalog);
        this.apiVersion = trim(apiVersion);
    }

    /**
     * Reads the manifest of a jar (no class is read).
     *
     * @throws IOException when the jar cannot be read
     */
    public static ExtensionManifest read(File jar) throws IOException {
        try (JarFile jf = new JarFile(jar, false)) {
            Manifest mf = jf.getManifest();
            Attributes a = mf != null ? mf.getMainAttributes() : new Attributes();
            return new ExtensionManifest(jar, a.getValue(ID), a.getValue(VERSION), a.getValue(CATALOG),
                    a.getValue(API_VERSION), a.getValue(Attributes.Name.CLASS_PATH),
                    jf.getJarEntry(INDEX_LIST) != null);
        }
    }

    private static String trim(String s) {
        if (s == null) {
            return null;
        }
        s = s.trim();
        return s.isEmpty() ? null : s;
    }

    public File jar() {
        return jar;
    }

    /** @return the id, or null when missing */
    public String id() {
        return id;
    }

    public String version() {
        return version;
    }

    /** @return name of the catalog class */
    public String catalog() {
        return catalog;
    }

    /**
     * @return why the jar would make the class loader read other jars (a non-empty {@code Class-Path}, a
     * {@code META-INF/INDEX.LIST}), or null
     */
    public String linkProblem() {
        if (classPath != null) {
            return "unsupported Class-Path '" + classPath + "'";
        }
        return jarIndex ? "unsupported " + INDEX_LIST : null;
    }

    /**
     * @return why the Extension cannot be loaded (missing or malformed attribute, incompatible API version, {@link #linkProblem()}),
     * or null when the manifest is valid
     */
    public String problem() {
        if (id == null) {
            return "missing " + ID;
        }
        if (!ID_RE.matcher(id).matches()) {
            return "malformed " + ID + " '" + id + "'";
        }
        String link = linkProblem();
        if (link != null) {
            return link;
        }
        if (version == null) {
            return "missing " + VERSION;
        }
        if (catalog == null) {
            return "missing " + CATALOG;
        }
        if (!CLASS_RE.matcher(catalog).matches()) {
            return "malformed " + CATALOG + " '" + catalog + "'";
        }
        if (apiVersion == null) {
            return "missing " + API_VERSION;
        }
        Matcher m = API_RE.matcher(apiVersion);
        if (!m.matches()) {
            return "malformed " + API_VERSION + " '" + apiVersion + "'";
        }
        int major;
        int minor;
        try {
            major = Integer.parseInt(m.group(1));
            minor = Integer.parseInt(m.group(2));
        } catch (NumberFormatException e) {
            return "malformed " + API_VERSION + " '" + apiVersion + "'";
        }
        if (major != ApiVersion.MAJOR || minor > ApiVersion.MINOR) {
            return "incompatible " + API_VERSION + " " + apiVersion + " (agent API " + ApiVersion.string() + ")";
        }
        return null;
    }
}
