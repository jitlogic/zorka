package com.jitlogic.zico.app.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import picocli.CommandLine;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Model.OptionSpec;

/** The README section "Command line" names every command and every option of {@link ZicoCommand}. */
class ReadmeCliTest {

    @Test
    void readmeSectionMentionsEveryCommandAndOption() throws Exception {
        String readme = Files.readString(Path.of("../README.md"));
        int from = readme.indexOf("\n## Command line\n");
        assertThat(from).as("README.md has a section '## Command line'").isNotNegative();
        int to = readme.indexOf("\n## ", from + 1);
        String section = readme.substring(from, to < 0 ? readme.length() : to);

        assertThat(missing(new CommandLine(new ZicoCommand()).getCommandSpec(), section))
                .as("commands and options missing from README.md § Command line")
                .isEmpty();
        assertThat(section).contains("`0`", "`1`", "`2`");
    }

    @Test
    void missingReportsWhatTheSectionLacks() {
        CommandSpec spec = new CommandLine(new ZicoCommand()).getCommandSpec();
        assertThat(missing(spec, "serve search show replay passwd --dir")).contains("search --trace", "show --format", "replay --url").doesNotContain("search", "serve");
    }

    private static List<String> missing(CommandSpec spec, String section) {
        List<String> missing = new ArrayList<>();
        for (CommandLine sub : spec.subcommands().values().stream().distinct().toList()) {
            String name = sub.getCommandName();
            if (!section.contains(name)) {
                missing.add(name);
            }
            for (OptionSpec o : sub.getCommandSpec().options()) {
                if (!section.contains(o.longestName())) {
                    missing.add(name + " " + o.longestName());
                }
            }
        }
        for (OptionSpec o : spec.options()) {
            if (!section.contains(o.longestName())) {
                missing.add(o.longestName());
            }
        }
        return missing;
    }
}
