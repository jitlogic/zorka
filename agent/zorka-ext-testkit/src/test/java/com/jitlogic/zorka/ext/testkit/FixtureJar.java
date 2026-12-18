package com.jitlogic.zorka.ext.testkit;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URL;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

/** Writes Extension jars and class directories of fixture classes (with their {@code $} classes) for tests. */
final class FixtureJar {

    static final String KIT_CATALOG = "com.jitlogic.zorka.ext.testkit.fixture.KitCatalog";

    private FixtureJar() {
    }

    /** A valid manifest for the {@code kit} Extension (id {@code kit}, version 1.2.3). */
    static String[] kitManifest() {
        return new String[]{"Zorka-Extension-Id", "kit", "Zorka-Extension-Version", "1.2.3",
                "Zorka-Extension-Catalog", KIT_CATALOG, "Zorka-Api-Version", "1.0"};
    }

    static File jar(File dir, String name, String[] manifest, Class<?>... classes) throws IOException {
        Manifest mf = new Manifest();
        mf.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        for (int i = 0; i + 1 < manifest.length; i += 2) {
            mf.getMainAttributes().putValue(manifest[i], manifest[i + 1]);
        }
        File jar = new File(dir, name);
        try (OutputStream os = new FileOutputStream(jar); JarOutputStream jos = new JarOutputStream(os, mf)) {
            for (Class<?> c : classes) {
                for (File f : classFiles(c)) {
                    jos.putNextEntry(new JarEntry(c.getPackage().getName().replace('.', '/') + "/" + f.getName()));
                    jos.write(Files.readAllBytes(f.toPath()));
                    jos.closeEntry();
                }
            }
        }
        return jar;
    }

    /** Copies the class files of the given classes under {@code root}, in their package directories. */
    static File classesDir(File root, Class<?>... classes) throws IOException {
        for (Class<?> c : classes) {
            File pkg = new File(root, c.getPackage().getName().replace('.', '/'));
            if (!pkg.isDirectory() && !pkg.mkdirs()) {
                throw new IOException("Cannot create " + pkg);
            }
            for (File f : classFiles(c)) {
                Files.copy(f.toPath(), new File(pkg, f.getName()).toPath());
            }
        }
        return root;
    }

    private static File[] classFiles(Class<?> c) throws IOException {
        URL url = c.getResource(c.getSimpleName() + ".class");
        if (url == null || !"file".equals(url.getProtocol())) {
            throw new IOException("Not a class file on disk: " + c);
        }
        File file = new File(url.getPath());
        final String simple = c.getSimpleName();
        File[] files = file.getParentFile().listFiles(
                (d, n) -> n.equals(simple + ".class") || (n.startsWith(simple + "$") && n.endsWith(".class")));
        if (files == null || files.length == 0) {
            throw new IOException("No class files for " + c);
        }
        Arrays.sort(files);
        return files;
    }
}
