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
package com.jitlogic.zorka.core.spy.plugins;

import com.jitlogic.zorka.common.util.AttrPath;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.api.SpyProcessor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;

/**
 * Recursively fetches object attribute according to predefined attribute chain
 * with the semantics of ObjectInspector.get().
 *
 * @author rafal.lewczuk@jitlogic.com
 */
public class GetterProcessor implements SpyProcessor {

    /**
     * Logger
     */
    private Logger log = LoggerFactory.getLogger(this.getClass());

    /**
     * Source field
     */
    private String srcField;

    /**
     * Destination field
     */
    private String dstField;

    /**
     * Attribute chain
     */
    private Object[] attrChain;

    /**
     * Reads the attribute chain
     */
    private final AttrPath path;

    /**
     * Creates new getter processor.
     *
     * @param srcField  source field
     * @param dstField  destination field
     * @param attrChain attribute chain
     */
    public GetterProcessor(String srcField, String dstField, Object... attrChain) {
        this.srcField = srcField;
        this.dstField = dstField;
        this.attrChain = attrChain;
        this.path = AttrPath.of(attrChain);
    }


    @Override
    public Map<String, Object> process(Map<String, Object> record) {
        Object val = path.read(record.get(srcField));

        if (log.isDebugEnabled()) {
            log.debug("Final result: '" + ZorkaUtil.castString(val) + "' stored to slot " + dstField);
        }

        record.put(dstField, val);

        return record;
    }
}
