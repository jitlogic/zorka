package com.jitlogic.zico.collector;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * zico uses only the low-level parts of zorka-common (spec § zorka-common); its collector classes ({@code
 * Collector}, {@code AgentSession}, {@code TraceMetadataIndexer}, {@code MemoryChunkStore}, extractors) are banned.
 */
class ZorkaCommonUsageTest {

    private static final String CBOR = "com.jitlogic.zorka.common.cbor.";
    private static final Set<String> ALLOWED = Set.of(
            "com.jitlogic.zorka.common.collector.AgentDataHandler",
            "com.jitlogic.zorka.common.collector.SymbolDataExtractor",
            "com.jitlogic.zorka.common.collector.SymbolDataRetriever",
            "com.jitlogic.zorka.common.collector.TraceChunkData",
            "com.jitlogic.zorka.common.tracedata.SymbolRegistry",
            "com.jitlogic.zorka.common.tracedata.SymbolicMethod",
            "com.jitlogic.zorka.common.util.ZorkaUtil");
    private static final Pattern REF = Pattern.compile("com\\.jitlogic\\.zorka\\.[\\w.]*[\\w*]");

    @Test
    void mainSourcesUseOnlyAllowedZorkaCommonClasses() throws IOException {
        List<String> found = new ArrayList<>();
        List<String> violations = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                Matcher m = REF.matcher(Files.readString(f));
                while (m.find()) {
                    String ref = m.group();
                    found.add(ref);
                    if (!allowed(ref)) {
                        violations.add(f + ": " + ref);
                    }
                }
            }
        }

        assertThat(found).as("the scan sees the sources").isNotEmpty();
        assertThat(violations).isEmpty();
    }

    @Test
    void bannedCollectorClassesAreRecognised() {
        assertThat(allowed("com.jitlogic.zorka.common.collector.AgentSession")).isFalse();
        assertThat(allowed("com.jitlogic.zorka.common.collector.TraceMetadataIndexer")).isFalse();
        assertThat(allowed("com.jitlogic.zorka.common.collector.*")).isFalse();
        assertThat(allowed("com.jitlogic.zorka.common.cbor.TraceDataReader")).isTrue();
        assertThat(allowed("com.jitlogic.zorka.common.tracedata.SymbolRegistry")).isTrue();
    }

    private static boolean allowed(String ref) {
        if (ref.startsWith(CBOR)) {
            return ref.indexOf('.', CBOR.length()) < 0;
        }
        String cls = ref;
        // static imports and member references: com.x.ZorkaUtil.gzip
        while (!cls.isEmpty()) {
            if (ALLOWED.contains(cls)) {
                return true;
            }
            int dot = cls.lastIndexOf('.');
            if (dot < 0 || !Character.isLowerCase(cls.charAt(dot + 1)) && !cls.endsWith("*")) {
                return false;
            }
            cls = cls.substring(0, dot);
        }
        return false;
    }
}
