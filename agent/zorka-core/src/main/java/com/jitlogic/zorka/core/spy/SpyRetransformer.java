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

package com.jitlogic.zorka.core.spy;


import java.util.Set;
import java.util.function.Predicate;

public interface SpyRetransformer {

    boolean retransform(SpyMatcherSet oldSet, SpyMatcherSet newSet, boolean isSdef);

    boolean retransform(Set<String> classNames);

    boolean isEnabled();

    Class[] getAllLoadedClasses();

    /**
     * Retransforms, in the background, the loaded classes of the given names that the filter accepts; names not yet
     * loaded are waited for, for a limited time.
     *
     * @param names concurrent set, which the retransformer takes over
     */
    default void retransformWhenLoaded(Set<String> names, Predicate<Class<?>> filter) {
    }
}
