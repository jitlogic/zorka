package com.jitlogic.zico.store.files;

import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.collector.TraceStoreContractTest;
import java.nio.file.Path;
import java.time.Clock;

/** Gzip, 4 KB segments, queried through a read-only Store opened on the closed Store's directory. */
class GzipFilesStoreContractTest extends TraceStoreContractTest {

    private Path dir;

    @Override
    protected TraceStore createStore(Path tempDir) {
        dir = tempDir;
        return FilesStore.open(new FilesStoreConfig(tempDir, 4 * 1024, Compression.GZIP, 1L << 30, null),
                Clock.systemUTC());
    }

    @Override
    protected TraceStore afterIngest(TraceStore written) {
        written.close();
        return FilesStore.readOnly(dir);
    }
}
