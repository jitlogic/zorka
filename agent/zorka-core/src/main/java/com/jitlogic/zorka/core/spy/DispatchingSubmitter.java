/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.spy;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.ext.ModuleFaults;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static com.jitlogic.zorka.core.spy.SpyLib.*;

/**
 * Dispatching submitter receives submissions from probes, groups them (if needed) and sends through proper processing
 * chains defined in associated sdefs.
 *
 * @author rafal.lewczuk@jitlogic.com
 */
public class DispatchingSubmitter implements SpySubmitter {

    /**
     * Logger
     */
    private Logger log = LoggerFactory.getLogger(this.getClass());

    /**
     * Spy class transformer
     */
    private SpyClassTransformer transformer;

    /**
     * Per-thread state: the submission stack associates results from method entry probes with results from
     * return/error probes; next to it, the guard stack holds the re-entry guard id each stacked entry raised (0 for
     * none), so an exit releases exactly what its entry raised; the guard depths count active calls by guard id.
     */
    private static final class ThreadState {
        @SuppressWarnings("unchecked")
        Map<String, Object>[] records = new Map[16];
        /** Number of stacked entries in {@link #records} and {@link #guardStack}. */
        int size;
        int[] guardStack = new int[16];
        int[] guardDepth = new int[8];

        /** @return depth before the increment */
        int enter(int guardId) {
            if (guardId >= guardDepth.length) {
                guardDepth = Arrays.copyOf(guardDepth, Math.max(guardId + 1, guardDepth.length * 2));
            }
            return guardDepth[guardId]++;
        }

        /** Stacks an entry's record with the guard id the entry raised (0 for none). */
        void push(Map<String, Object> record, int guardId) {
            if (size >= records.length) {
                records = Arrays.copyOf(records, size * 2);
                guardStack = Arrays.copyOf(guardStack, size * 2);
            }
            records[size] = record;
            guardStack[size] = guardId;
            size++;
        }

        /** @return the top record; the stack must not be empty */
        Map<String, Object> peek() {
            return records[size - 1];
        }

        /** Unstacks the top record and releases the guard its entry raised; the stack must not be empty. */
        Map<String, Object> pop() {
            Map<String, Object> record = records[--size];
            records[size] = null; // a record must not stay reachable after its call
            int guardId = guardStack[size];
            if (guardId != 0) {
                guardDepth[guardId]--;
            }
            return record;
        }
    }

    private final ThreadLocal<ThreadState> threadState = new ThreadLocal<ThreadState>() {
        @Override
        protected ThreadState initialValue() {
            return new ThreadState();
        }
    };


    /**
     * Creates dispatching submitter.
     *
     * @param transformer class file transformer containing defined spy contexts
     *                    // TODO move spy context map out of class file transformer
     */
    public DispatchingSubmitter(SpyClassTransformer transformer) {
        this.transformer = transformer;
    }


    @Override
    public void submit(int stage, int id, int submitFlags, Object[] vals) {

        if (log.isDebugEnabled()) {
            log.debug("Submitted: stage=" + stage + ", id=" + id + ", flags=" + submitFlags);
        }

        SpyContext ctx = transformer.getContext(id);

        if (ctx == null) {
            if (submitFlags == SF_FLUSH) {
                dropOrphanedFrame(id);
            }
            return;
        }

        SpyDefinition sdef = ctx.getSpyDefinition();
        Map<String, Object> record;

        switch (submitFlags) {
            case SF_NONE:
                submitEntry(stage, ctx, sdef, vals);
                return;
            case SF_FLUSH:
                record = popFrame(stage, ctx, vals);
                break;
            case SF_IMMEDIATE:
                record = newRecord(stage, ctx, vals);
                break;
            default:
                log.error("Illegal submission flag: " + submitFlags + ". Creating empty records.");
                record = newRecord(stage, ctx, vals);
                break;
        }

        if (record == null || null == (record = process(stage, sdef, record))) {
            return;
        }

        AgentDiagnostics.inc(AgentDiagnostics.SPY_SUBMISSIONS);

        if (sdef.processorArray(ON_SUBMIT).length > 0) {
            markStage(ON_SUBMIT, record);
            process(ON_SUBMIT, sdef, record);
        }
    }


    /**
     * Entry of a method whose exit will flush the record: processes the entry chain and stacks the record. Every call
     * leaves exactly one stack entry, so the exit always pops its own: the skip marker stands for a record that is
     * not to be processed at exit (inner call of an active re-entry guard, entry chain that dropped the record).
     */
    private void submitEntry(int stage, SpyContext ctx, SpyDefinition sdef, Object[] vals) {
        ThreadState ts = threadState.get();
        int guardId = sdef.getGuardId();

        if (guardId != 0 && ts.enter(guardId) > 0) {
            ts.push(ctx.skipMarker(), guardId);
            return;
        }

        Map<String, Object> record = process(stage, sdef, newRecord(stage, ctx, vals));
        ts.push(record != null ? record : ctx.skipMarker(), guardId);
    }


    /**
     * Pops the record stacked by the entry of the same call, releasing the re-entry guard it entered.
     *
     * @return the record with the exit's values, or null when the exit has nothing to process
     */
    private Map<String, Object> popFrame(int stage, SpyContext ctx, Object[] vals) {
        ThreadState ts = threadState.get();

        if (ts.size == 0) {
            log.error("Submission thread local stack mismatch (ctx=" + ctx + ", stage=" + stage + ", submitFlags=" + SF_FLUSH + ")");
            return newRecord(stage, ctx, vals);
        }

        // TODO check if record belongs to proper frame, warn if not
        Map<String, Object> record = ts.pop();
        SpyContext frameCtx = (SpyContext) record.get(".CTX");

        return record == frameCtx.skipMarker() ? null : fill(stage, record, vals);
    }


    /**
     * Exit submitted for a context that has been removed meanwhile (Module stopped or reloaded): its entry frame, if
     * it is on top of the stack, is dropped and the guard it entered is released.
     */
    private void dropOrphanedFrame(int id) {
        ThreadState ts = threadState.get();
        if (ts.size > 0) {
            SpyContext frameCtx = (SpyContext) ts.peek().get(".CTX");
            if (frameCtx.getId() == id) {
                ts.pop();
            }
        }
    }


    /**
     * The record of a new call, sized for the fields the context's probes will add: the context, the values fetched by
     * the probes of the given stage and that stage as the current and only one passed, each written once.
     */
    private static Map<String, Object> newRecord(int stage, SpyContext ctx, Object[] vals) {
        Map<String, Object> record = new HashMap<String, Object>(ctx.recordCapacity());
        record.put(".CTX", ctx);
        putValues(stage, ctx, record, vals);
        record.put(".STAGE", stage);
        record.put(".STAGES", 1 << stage);
        return record;
    }


    /** Notes the stage that is about to be processed: it is the current one and one of those passed. */
    private static void markStage(int stage, Map<String, Object> record) {
        record.put(".STAGES", (Integer) record.get(".STAGES") | (1 << stage));
        record.put(".STAGE", stage);
    }


    /**
     * Adds a later stage to the record of a call: the values fetched by its probes and the stage itself.
     *
     * @param stage  method bytecode point where probe has been installed (return, error)
     * @param record spy record of the call
     * @param vals   submitted values
     * @return the record
     */
    private static Map<String, Object> fill(int stage, Map<String, Object> record, Object[] vals) {

        putValues(stage, (SpyContext) record.get(".CTX"), record, vals);
        markStage(stage, record);

        return record;
    }


    /** Stores values fetched by the probes of the given stage of the context's definition in the record. */
    private static void putValues(int stage, SpyContext ctx, Map<String, Object> record, Object[] vals) {
        SpyProbe[] probes = ctx.getSpyDefinition().probeArray(stage);

        // TODO check if vals.length == probes.length and log something here ...

        for (int i = 0; i < probes.length; i++) {
            record.put(probes[i].getDstField(), vals[i]);
        }
    }


    /**
     * Processes specified processing chain of sdef in record
     *
     * @param stage  chain ID
     * @param sdef   spy definition with configured processing chains
     * @param record spy record (input), its stage already marked
     * @return spy record (output) or null if record should not be further processed
     */
    private Map<String, Object> process(int stage, SpyDefinition sdef, Map<String, Object> record) {
        SpyProcessor[] processors = sdef.processorArray(stage);

        if (log.isDebugEnabled()) {
            log.debug("Processing records (stage=" + stage + ")");
        }

        for (SpyProcessor processor : processors) {
            try {
                if (null == (record = processor.process(record))) {
                    break;
                }
            } catch (Throwable e) {
                // This has to catch everything, even OOM.
                ModuleFaults faults = sdef.getFaults();
                if (faults != null) {
                    faults.error(e, processor);
                    continue;
                }
                log.error("Error processing record {} (on processor {}, stage={})",
                        ZorkaUtil.castString(record), ZorkaUtil.castString(processor), stage, e);
            }
        }

        return record;
    }

}
