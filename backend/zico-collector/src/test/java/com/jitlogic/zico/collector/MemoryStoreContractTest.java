package com.jitlogic.zico.collector;

import com.jitlogic.zico.collector.memory.MemoryStore;
import com.jitlogic.zico.collector.memory.MemoryStoreConfig;
import java.nio.file.Path;

/** Self-check of {@link TraceStoreContractTest}: the memory Store against itself. */
class MemoryStoreContractTest extends TraceStoreContractTest {

    @Override
    protected TraceStore createStore(Path tempDir) {
        return new MemoryStore(new MemoryStoreConfig(1L << 30));
    }
}
