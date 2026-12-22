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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.core.spy.plugins.ProcAttrProcessor;
import com.jitlogic.zorka.core.test.dyn.GlueFixtures;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Test;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

public class ProcAttrProcessorUnitTest extends ZorkaFixture {

    @Test
    public void nullValueOfUnprintableRecordGivesOneWarning() {
        // the tracer library is not used when there is nothing to process
        ProcAttrProcessor processor = new ProcAttrProcessor(null, TracerLib.PA_WARN_ON_NULL, "x.", "MISSING");
        Map<String, Object> record = ZorkaUtil.map("E0", new GlueFixtures.Hostile());

        MemoryTrapper trapper = new MemoryTrapper();
        ZorkaTrapper oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain();

        try {
            assertSame(record, processor.process(record));

            int warnings = 0;
            for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
                if (m.getLogLevel() == ZorkaLogLevel.WARN
                        && ProcAttrProcessor.class.getSimpleName().equals(m.getTag())) {
                    warnings++;
                }
            }
            assertEquals(1, warnings);
        } finally {
            ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
        }
    }
}
