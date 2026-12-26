package com.jitlogic.zico.console;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Everything the console serves comes from the jar: no template or static file names another host. */
class ExternalReferencesTest {

    /** An {@code http(s)://} string, or a protocol-relative link in an attribute or a stylesheet. */
    private static final Pattern EXTERNAL = Pattern.compile(
            "https?://[^\\s\"'<>()\\\\`,;{}\\[\\]]+|(?:\\b(?:src|href)\\s*=\\s*[\"']|url\\(\\s*[\"']?)//[^\\s\"')]*");

    /** XML names in inline icons, never fetched. */
    private static final Set<String> NAMESPACES = Set.of("http://www.w3.org/2000/svg", "http://www.w3.org/1999/xlink");

    private static final Path STATIC = Path.of("src/main/resources/com/jitlogic/zico/console/static");

    private static List<String> external(String name, String text) {
        List<String> found = new ArrayList<>();
        Matcher m = EXTERNAL.matcher(text);
        while (m.find()) {
            if (!NAMESPACES.contains(m.group())) {
                found.add(name + " mentions " + m.group());
            }
        }
        return found;
    }

    @Test
    void theScanFindsAnExternalUrl() {
        assertThat(external("x", "<script src=\"https://cdn.example/a.js\"></script><link href='//cdn.example/b'>"))
                .hasSize(2);
    }

    @Test
    void noTemplateOrStaticFileNamesAnotherHost() throws IOException {
        List<Path> files = new ArrayList<>();
        for (Path directory : List.of(Path.of("src/main/jte"), STATIC)) {
            try (Stream<Path> walk = Files.walk(directory)) {
                walk.filter(Files::isRegularFile).forEach(files::add);
            }
        }
        assertThat(files).hasSizeGreaterThan(15);

        List<String> found = new ArrayList<>();
        for (Path file : files) {
            found.addAll(external(file.toString(), Files.readString(file)));
        }
        try (InputStream htmx = getClass().getResourceAsStream("static/js/htmx.min.js")) {
            found.addAll(external("htmx.min.js", new String(htmx.readAllBytes(), StandardCharsets.UTF_8)));
        }
        assertThat(found).isEmpty();
    }
}
