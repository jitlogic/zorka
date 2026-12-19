package com.jitlogic.zorka.core.test.ext.support;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

/**
 * Writes small Extension jars for tests: a manifest and the {@code .class} files of one fixture package (including
 * nested and lambda-holder {@code $} classes) copied from the test classes directory, so that an Extension class
 * loader defines them again.
 */
public final class TestExtJar {

    /** Base package of the fixtures; {@code fixturePackage} arguments are relative to it. */
    public static final String FIXTURES = "com.jitlogic.zorka.core.test.ext.fixtures";

    private TestExtJar() {
    }

    /**
     * @param dir            target directory
     * @param fileName       jar file name
     * @param fixturePackage fixture package name below {@link #FIXTURES}, e.g. {@code okext}
     * @param attrs          manifest attributes as name/value pairs (a null value omits the attribute)
     * @return the written jar
     */
    public static File write(File dir, String fileName, String fixturePackage, String... attrs) throws IOException {
        Manifest mf = new Manifest();
        mf.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        for (int i = 0; i + 1 < attrs.length; i += 2) {
            if (attrs[i + 1] != null) {
                mf.getMainAttributes().putValue(attrs[i], attrs[i + 1]);
            }
        }

        String path = (FIXTURES + "." + fixturePackage).replace('.', '/');
        URL url = TestExtJar.class.getClassLoader().getResource(path);
        if (url == null) {
            throw new IOException("No fixture package directory: " + path);
        }
        File pkgDir;
        try {
            pkgDir = new File(url.toURI());
        } catch (Exception e) {
            throw new IOException(e);
        }
        File[] classes = pkgDir.listFiles((d, n) -> n.endsWith(".class"));
        if (classes == null || classes.length == 0) {
            throw new IOException("No classes in " + pkgDir);
        }
        Arrays.sort(classes);

        File jar = new File(dir, fileName);
        try (OutputStream os = new FileOutputStream(jar); JarOutputStream jos = new JarOutputStream(os, mf)) {
            for (File c : classes) {
                jos.putNextEntry(new JarEntry(path + "/" + c.getName()));
                jos.write(Files.readAllBytes(c.toPath()));
                jos.closeEntry();
            }
        }
        return jar;
    }

    /**
     * Writes a valid manifest for an Extension made of a fixture package.
     *
     * @param catalogClass simple name of the catalog class in the fixture package
     */
    public static File extension(File dir, String fileName, String fixturePackage, String id, String catalogClass)
            throws IOException {
        return write(dir, fileName, fixturePackage,
                "Zorka-Extension-Id", id,
                "Zorka-Extension-Version", "1.2.3",
                "Zorka-Extension-Catalog", FIXTURES + "." + fixturePackage + "." + catalogClass,
                "Zorka-Api-Version", "1.0");
    }

    /** Rewrites a jar with one more entry (the manifest, if any, and the other entries are kept). */
    public static File addEntry(File jar, String name, byte[] content) throws IOException {
        File tmp = new File(jar.getPath() + ".tmp");
        try (JarFile jf = new JarFile(jar, false);
             OutputStream os = new FileOutputStream(tmp);
             JarOutputStream jos = jf.getManifest() != null
                     ? new JarOutputStream(os, jf.getManifest()) : new JarOutputStream(os)) {
            for (Enumeration<JarEntry> en = jf.entries(); en.hasMoreElements(); ) {
                JarEntry e = en.nextElement();
                if (e.getName().equals(JarFile.MANIFEST_NAME)) {
                    continue;
                }
                jos.putNextEntry(new JarEntry(e.getName()));
                try (InputStream is = jf.getInputStream(e)) {
                    byte[] buf = new byte[8192];
                    for (int n; (n = is.read(buf)) > 0; ) {
                        jos.write(buf, 0, n);
                    }
                }
                jos.closeEntry();
            }
            jos.putNextEntry(new JarEntry(name));
            jos.write(content);
            jos.closeEntry();
        }
        Files.move(tmp.toPath(), jar.toPath(), StandardCopyOption.REPLACE_EXISTING);
        return jar;
    }

    /** Writes a file named like a jar that is not a zip file. */
    public static File garbage(File dir, String fileName) throws IOException {
        File f = new File(dir, fileName);
        Files.write(f.toPath(), "this is not a jar".getBytes("UTF-8"));
        return f;
    }
}
