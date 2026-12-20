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

/** Moves the open Async Span (or hand-off) of the object in one record field to the object in another. */
public class AsyncRekeyProcessor implements SpyProcessor {

    private final TracerLib tracerLib;
    private final String oldKeyField;
    private final String newKeyField;

    public AsyncRekeyProcessor(TracerLib tracerLib, String oldKeyField, String newKeyField) {
        this.tracerLib = tracerLib;
        this.oldKeyField = oldKeyField;
        this.newKeyField = newKeyField;
    }

    @Override
    public Map<String, Object> process(Map<String, Object> record) {
        tracerLib.asyncSpanRekey(record.get(oldKeyField), record.get(newKeyField));
        return record;
    }
}
