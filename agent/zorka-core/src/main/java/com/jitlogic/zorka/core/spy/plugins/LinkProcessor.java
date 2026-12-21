/*
 * Copyright (c) 2012-2020 Rafał Lewczuk All Rights Reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.jitlogic.zorka.core.spy.plugins;

import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.TracerLib;

import java.util.Collection;
import java.util.Map;

/**
 * Adds the trace context of a carrier (or of each carrier of a collection or array) as a link of the current Span.
 * Elements without a parseable context are skipped; a failing carrier never reaches the application.
 */
public class LinkProcessor implements SpyProcessor {

    private final TracerLib tracerLib;
    private final String carrierField;
    private final CarrierAccess access;

    public LinkProcessor(TracerLib tracerLib, String carrierField, CarrierAccess access) {
        this.tracerLib = tracerLib;
        this.carrierField = carrierField;
        this.access = access;
    }

    @Override
    public Map<String, Object> process(Map<String, Object> rec) {
        Object field = carrierField != null ? rec.get(carrierField) : null;
        if (field == null || access == null) {
            return rec;
        }
        try {
            if (field instanceof Collection) {
                for (Object carrier : (Collection<?>) field) {
                    linkOf(carrier);
                }
            } else if (field instanceof Object[]) {
                for (Object carrier : (Object[]) field) {
                    linkOf(carrier);
                }
            } else {
                linkOf(field);
            }
        } catch (Throwable e) {
            // an application collection that fails to iterate keeps the links read so far
        }
        return rec;
    }

    private void linkOf(final Object carrier) {
        if (carrier == null) {
            return;
        }
        try {
            String link = TraceContextHeaders.existingLink(access, carrier);
            if (link != TraceContextHeaders.NO_CONTEXT && !link.isEmpty()) {
                tracerLib.addLink(link);
            }
        } catch (Throwable e) {
            // a carrier of the application must never break it
        }
    }
}
