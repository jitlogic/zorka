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

package com.jitlogic.zorka.core.spy.plugins;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.TracerLib;

import java.util.Map;

/** Sets an attribute of the open Async Span of the object in a record field, from a record field. */
public class AsyncAttrProcessor implements SpyProcessor {

    private final TracerLib tracerLib;
    private final String keyField;
    private final String attrName;
    private final int attrId;
    private final String srcField;

    public AsyncAttrProcessor(TracerLib tracerLib, String keyField, String attrName, String srcField) {
        this.tracerLib = tracerLib;
        this.keyField = keyField;
        this.attrName = attrName;
        this.attrId = tracerLib.attrId(attrName);
        this.srcField = srcField;
    }

    @Override
    public Map<String, Object> process(Map<String, Object> record) {
        Object key = record.get(keyField);
        if (key != null) {
            tracerLib.asyncSpanAttrById(key, attrId, record.get(srcField));
        }
        return record;
    }
}
