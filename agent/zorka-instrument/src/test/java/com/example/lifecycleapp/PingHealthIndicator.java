/*
 * Copyright 2012-2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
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
package com.example.lifecycleapp;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;

/** A Boot 4 indicator. */
public class PingHealthIndicator implements HealthIndicator, Outcomes {

    private volatile Object outcome = "UP";

    @Override
    public void set(Object outcome) {
        this.outcome = outcome;
    }

    @Override
    public Health health() {
        if (outcome instanceof RuntimeException) {
            throw (RuntimeException) outcome;
        }
        if ("no-status".equals(outcome)) {
            return new Health((Status) null);
        }
        return outcome == null ? null : new Health((String) outcome);
    }
}
