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

import org.springframework.boot.actuate.health.AbstractHealthIndicator;
import org.springframework.boot.actuate.health.Health;

/** A Boot 3 indicator that extends Boot's base class; its outcome is a status code or an exception to throw. */
public class ToggleHealthIndicator extends AbstractHealthIndicator implements Outcomes {

    private volatile Object outcome = "UP";

    @Override
    public void set(Object outcome) {
        this.outcome = outcome;
    }

    @Override
    protected Health doHealthCheck() {
        if (outcome instanceof RuntimeException) {
            throw (RuntimeException) outcome;
        }
        return new Health((String) outcome);
    }
}
