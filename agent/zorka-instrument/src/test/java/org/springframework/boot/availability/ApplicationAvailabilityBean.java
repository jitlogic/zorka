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
package org.springframework.boot.availability;

import org.springframework.context.ApplicationListener;

/** Fake of Boot's availability bean: it keeps the last state. */
public class ApplicationAvailabilityBean implements ApplicationListener<AvailabilityChangeEvent<?>> {

    private volatile Object last;

    @Override
    public void onApplicationEvent(AvailabilityChangeEvent<?> event) {
        last = event.getState();
    }

    public Object getLast() {
        return last;
    }
}
