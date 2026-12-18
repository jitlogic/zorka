package com.jitlogic.zico.collector;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zorka.common.cbor.CborDataReader;
import com.jitlogic.zorka.common.cbor.CborDataWriter;
import com.jitlogic.zorka.common.cbor.TraceDataProcessor;
import com.jitlogic.zorka.common.cbor.TraceDataReader;
import com.jitlogic.zorka.common.cbor.TraceDataWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Proves the vendored zorka-common resolves and its CBOR codec runs on this JDK. */
class ZorkaCommonSmokeTest {

    @Test
    void stringAndMethodDefinitionsSurviveACborRoundTrip() {
        CborDataWriter cbor = new CborDataWriter(512, 512);
        TraceDataWriter writer = new TraceDataWriter(cbor);
        writer.stringRef(1, "com.example.Foo");
        writer.stringRef(2, "bar");
        writer.stringRef(3, "()V");
        writer.methodRef(4, 1, 2, 3);

        Recorder recorder = new Recorder();
        new TraceDataReader(new CborDataReader(cbor.toByteArray()), recorder).run();

        assertThat(recorder.events).containsExactly(
                "string 1 com.example.Foo",
                "string 2 bar",
                "string 3 ()V",
                "method 4 1 2 3");
    }

    /** Records only what the test needs; every other callback is a no-op. */
    private static final class Recorder implements TraceDataProcessor {
        final List<String> events = new ArrayList<>();

        @Override
        public void stringRef(int symbolId, String symbol) {
            events.add("string " + symbolId + " " + symbol);
        }

        @Override
        public void methodRef(int symbolId, int classId, int methodId, int signatureId) {
            events.add("method " + symbolId + " " + classId + " " + methodId + " " + signatureId);
        }

        @Override
        public void traceStart(int pos, long tstart, int methodId) {}

        @Override
        public void traceEnd(int pos, long tstop, long calls, int flags) {}

        @Override
        public void traceBegin(long tstamp, int ttypeId, long spanId, long parentId) {}

        @Override
        public void traceAttr(int attrId, Object attrVal) {}

        @Override
        public void traceAttr(int ttypeId, int attrId, Object attrVal) {}

        @Override
        public void exception(long excId, int classId, String message, long cause,
                List<int[]> stackTrace, Map<Integer, Object> attrs) {}

        @Override
        public void exceptionRef(long excId) {}
    }
}
