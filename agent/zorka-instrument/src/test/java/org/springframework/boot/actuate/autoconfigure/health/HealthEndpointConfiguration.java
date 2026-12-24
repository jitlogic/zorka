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
package org.springframework.boot.actuate.autoconfigure.health;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.boot.actuate.health.ReactiveHealthIndicator;

/**
 * Fake of Boot 3's configuration, under Boot's names: the adapter of a reactive indicator is an anonymous class that
 * captures the parameter {@code indicator}, so javac gives it the field {@code val$indicator} as in Boot.
 */
public class HealthEndpointConfiguration {

    public static class AdaptedReactiveHealthContributors {

        public static HealthIndicator adapt(final ReactiveHealthIndicator indicator) {
            return new HealthIndicator() {
                @Override
                public Health getHealth(boolean includeDetails) {
                    return indicator.blockingHealth();
                }

                @Override
                public Health health() {
                    return indicator.blockingHealth();
                }
            };
        }

        /** An adapter that captured nothing: it has no {@code val$indicator}. */
        public static HealthIndicator empty() {
            return new HealthIndicator() {
                @Override
                public Health health() {
                    return null;
                }
            };
        }
    }
}
