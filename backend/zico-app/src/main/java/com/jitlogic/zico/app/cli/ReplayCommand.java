package com.jitlogic.zico.app.cli;

import com.jitlogic.zico.store.files.SpanJson;
import com.jitlogic.zico.testkit.RawDumpEntry;
import com.jitlogic.zico.testkit.RawDumpReader;
import com.jitlogic.zico.testkit.ReplayClient;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/** Sends the entries of a Raw Dump to a running zico, in file order. */
@Command(name = "replay", mixinStandardHelpOptions = true, sortOptions = false,
        description = "Replay a Raw Dump to a running server; prints the counts as JSON. "
                + "Exit 0: every entry accepted, 1: the dump has no entries, 2: otherwise.")
final class ReplayCommand extends ToolCommand {

    @Parameters(index = "0", paramLabel = "<dump.jsonl>", description = "Raw Dump file")
    Path dump;

    @Option(names = "--url", paramLabel = "<url>", defaultValue = "http://127.0.0.1:8640",
            description = "Server base URL (default: ${DEFAULT-VALUE})")
    String url;

    @Override
    public Integer call() throws IOException {
        List<RawDumpEntry> entries = RawDumpReader.read(dump);
        ReplayClient client = new ReplayClient(URI.create(url));
        int accepted = 0;
        int unauthorized = 0;
        int failed = 0;
        for (RawDumpEntry e : entries) {
            try {
                int status = client.send(e);
                if (status >= 200 && status < 300) {
                    accepted++;
                } else if (status == 401) {
                    unauthorized++;
                } else {
                    failed++;
                }
            } catch (InterruptedIOException ex) {
                throw ex;
            } catch (IOException ex) {
                failed++;
            }
        }
        ObjectNode n = JsonNodeFactory.instance.objectNode();
        n.put("sent", entries.size());
        n.put("accepted", accepted);
        n.put("unauthorized", unauthorized);
        n.put("failed", failed);
        out().println(SpanJson.write(n));
        if (entries.isEmpty()) {
            return 1;
        }
        return accepted == entries.size() ? 0 : 2;
    }
}
