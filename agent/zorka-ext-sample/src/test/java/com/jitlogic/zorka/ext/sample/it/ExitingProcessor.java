package com.jitlogic.zorka.ext.sample.it;

import com.jitlogic.zorka.api.SpyProcessor;

import java.util.Map;

/**
 * Class added to a copy of the sample jar to make it violate the Policy Check ({@code System.exit}). Never loaded or
 * run.
 */
public class ExitingProcessor implements SpyProcessor {

    @Override
    public Map<String, Object> process(Map<String, Object> record) {
        System.exit(1);
        return record;
    }
}
