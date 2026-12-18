package com.jitlogic.zico.app.cli;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Enumeration;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import picocli.CommandLine.IVersionProvider;

/**
 * The {@code Implementation-Version} of the jar. Inside the Boot jar the class's Package carries none, so the
 * manifests on the class path are searched for the one of this application.
 */
final class VersionProvider implements IVersionProvider {

    private static final String START_CLASS = "com.jitlogic.zico.app.ZicoMain";

    @Override
    public String[] getVersion() {
        String v = VersionProvider.class.getPackage().getImplementationVersion();
        if (v == null) {
            v = fromManifests();
        }
        return new String[] {"zico " + (v != null ? v : "(unknown version)")};
    }

    private static String fromManifests() {
        try {
            Enumeration<URL> urls = VersionProvider.class.getClassLoader().getResources("META-INF/MANIFEST.MF");
            while (urls.hasMoreElements()) {
                try (InputStream in = urls.nextElement().openStream()) {
                    Attributes a = new Manifest(in).getMainAttributes();
                    String v = a.getValue("Implementation-Version");
                    if (v != null && (START_CLASS.equals(a.getValue("Start-Class"))
                            || "zico-app".equals(a.getValue("Implementation-Title")))) {
                        return v;
                    }
                }
            }
        } catch (IOException e) {
            // fall through: version unknown
        }
        return null;
    }
}
