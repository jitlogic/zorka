package com.jitlogic.zico.store.files;

import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.collector.TraceStoreContractTest;
import java.nio.file.Path;
import java.time.Clock;

/** Uncompressed, 4 KB segments (paging crosses segments), queried through the read-write Store. */
class FilesStoreContractTest extends TraceStoreContractTest {

    @Override
    protected TraceStore createStore(Path tempDir) {
        return FilesStore.open(new FilesStoreConfig(tempDir, 4 * 1024, Compression.NONE, 1L << 30, null),
                Clock.systemUTC());
    }
}
