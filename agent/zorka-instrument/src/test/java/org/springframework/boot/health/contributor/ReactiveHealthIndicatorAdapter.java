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
package org.springframework.boot.health.contributor;

/** Fake of Boot 4's adapter, under Boot's name: it blocks on a reactive indicator held in {@code delegate}. */
public class ReactiveHealthIndicatorAdapter implements HealthIndicator {

    private final ReactiveHealthIndicator delegate;

    public ReactiveHealthIndicatorAdapter(ReactiveHealthIndicator delegate) {
        this.delegate = delegate;
    }

    @Override
    public Health health(boolean includeDetails) {
        return delegate.blockingHealth();
    }

    @Override
    public Health health() {
        return delegate.blockingHealth();
    }
}
