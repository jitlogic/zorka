package com.jitlogic.zorka.core.ext;

import com.jitlogic.zorka.api.SpyProcessor;

import java.util.Map;

/**
 * Processor of an Extension Module: does nothing while the Extension is tripped, and on any {@link Throwable}
 * counts it in the Module's {@link ModuleFaults} and passes the record on unchanged.
 */
public final class GuardedProcessor implements SpyProcessor {

    private final SpyProcessor processor;
    private final ModuleFaults faults;

    public GuardedProcessor(SpyProcessor processor, ModuleFaults faults) {
        this.processor = processor;
        this.faults = faults;
    }

    @Override
    public Map<String, Object> process(Map<String, Object> record) {
        if (faults.isTripped()) {
            return record;
        }
        try {
            return processor.process(record);
        } catch (Throwable e) {
            faults.error(e, processor);
            return record;
        }
    }

    @Override
    public String toString() {
        return "guarded(" + faults.moduleId() + ": " + processor + ")";
    }
}
