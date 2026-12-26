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
package com.jitlogic.zorka.agent;

import com.jitlogic.zorka.api.ModuleCatalog;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Writes fixture Extensions as jars; shared by the integration tests of the packaged jars of the Agent (test jar). */
public final class ExtensionJar {

    private ExtensionJar() {
    }

    /**
     * Writes the classes of the catalog's package, without those of packages below it, as an Extension jar.
     *
     * @param jar     file to write; its directory is created
     * @param id      Extension id
     * @param catalog catalog of the Extension, compiled into a directory
     */
    public static void write(Path jar, String id, Class<? extends ModuleCatalog> catalog)
            throws IOException, URISyntaxException {
        Manifest mf = new Manifest();
        Attributes attrs = mf.getMainAttributes();
        attrs.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        attrs.putValue("Zorka-Extension-Id", id);
        attrs.putValue("Zorka-Extension-Version", "1.0");
        attrs.putValue("Zorka-Extension-Catalog", catalog.getName());
        attrs.putValue("Zorka-Api-Version", "1.0");

        String path = catalog.getPackage().getName().replace('.', '/');
        Path classes = Paths.get(catalog.getProtectionDomain().getCodeSource().getLocation().toURI());
        List<Path> files;
        try (Stream<Path> found = Files.list(classes.resolve(path))) {
            files = found.filter(Files::isRegularFile).sorted().collect(Collectors.toList());
        }
        Files.createDirectories(jar.getParent());
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar), mf)) {
            for (Path file : files) {
                out.putNextEntry(new JarEntry(path + "/" + file.getFileName()));
                Files.copy(file, out);
                out.closeEntry();
            }
        }
    }
}
