package com.jitlogic.zico.app.agent;

import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** {@code zico.dump.*}: the Raw Dump of agent requests. */
@ConfigurationProperties("zico.dump")
public class ZicoDumpProperties {

    /** Whether every agent request is appended to the Raw Dump. */
    private boolean enabled;

    /** Raw Dump file (JSON lines); relative to the working directory. */
    private Path path = Path.of("log/agent-dump.jsonl");

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public Path getPath() {
        return path;
    }

    public void setPath(Path path) {
        this.path = path;
    }
}
