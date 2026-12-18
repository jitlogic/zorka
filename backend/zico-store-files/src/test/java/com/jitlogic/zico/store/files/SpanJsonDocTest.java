package com.jitlogic.zico.store.files;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.extract.CallTrees;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** The example line of {@code docs/dev/files-format.md} is a valid line. */
class SpanJsonDocTest {

    @Test
    void exampleLineOfTheFormatDocumentParses() throws Exception {
        String doc = Files.readString(Path.of("../../docs/dev/files-format.md"));
        Matcher m = Pattern.compile("```json\\n(.*?)\\n```", Pattern.DOTALL).matcher(doc);
        assertThat(m.find()).as("a ```json block in docs/dev/files-format.md").isTrue();
        String line = m.group(1);
        assertThat(line).doesNotContain("\n");

        Span s = SpanJson.parseLine(line, true);

        assertThat(s.traceId()).isNotEmpty();
        assertThat(CallTrees.of(s).method()).isNotEmpty();
        assertThat(SpanJson.write(SpanJson.spanNode(s, true))).isEqualTo(line);
    }
}
