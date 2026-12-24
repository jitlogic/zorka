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
package com.jitlogic.zorka.instrument.db.springdata;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.instrument.TypeCheck;

import java.lang.reflect.Method;

/**
 * Which repository method an invocation runs and of what kind, from the objects of Spring Data Commons 3.0 to 4.2. No
 * class is loaded; the answers are kept with the checked classes.
 */
final class RepositoryKinds {

    /** The kind of a method of the base class (CRUD) or of a custom implementation, which runs no query object. */
    static final String FRAGMENT = "fragment";

    private static final String OTHER = "other";

    private static final TypeCheck FRAGMENT_INVOKER = TypeCheck.of(
        "org.springframework.data.repository.core.support.RepositoryMethodInvoker$RepositoryFragmentMethodInvoker");

    private static final String PUBLISHER = "org.reactivestreams.Publisher";

    private static final String[] REACTIVE_PACKAGES = {
        "io.reactivex.", "kotlinx.coroutines.flow.", "io.smallrye.mutiny."};

    private final Dyn dyn;

    private final ClassValue<Boolean> reactiveTypes = new ClassValue<Boolean>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return isReactive(type);
        }
    };

    private final ClassValue<String> queryKinds = new ClassValue<String>() {
        @Override
        protected String computeValue(Class<?> type) {
            return kindOf(type.getSimpleName());
        }
    };

    RepositoryKinds(Dyn dyn) {
        this.dyn = dyn;
    }

    /**
     * @param invoker a {@code RepositoryMethodInvoker}
     * @return true when its method returns a reactive type or is a Kotlin {@code suspend} function, so that the store
     *     work runs after the invocation has returned
     */
    boolean reactive(Object invoker) {
        if (Boolean.TRUE.equals(dyn.field(invoker, "suspendedDeclaredMethod"))) {
            return true;
        }
        Object type = dyn.field(invoker, "returnedType");
        return type instanceof Class && reactiveTypes.get((Class<?>) type);
    }

    /** @return the simple name of a repository interface; null for what is no class */
    static String name(Object repository) {
        return repository instanceof Class ? ((Class<?>) repository).getSimpleName() : null;
    }

    /** @return the name of the method a {@code RepositoryMethodInvoker} runs; null when it cannot be read */
    String method(Object invoker) {
        Object method = dyn.field(invoker, "method");
        return method instanceof Method ? ((Method) method).getName() : null;
    }

    /** @return true when the {@code RepositoryMethodInvoker} runs a method of a fragment, not a query */
    boolean fragment(Object invoker) {
        return FRAGMENT_INVOKER.is(invoker);
    }

    /** @return the kind of a {@code RepositoryQuery}: how the query was given */
    String queryKind(Object query) {
        return query != null ? queryKinds.get(query.getClass()) : OTHER;
    }

    private static String kindOf(String query) {
        if (query.startsWith("PartTree")) {
            return "derived";
        }
        if (query.startsWith("Native")) {
            return "native";
        }
        if (query.startsWith("StringBased") || query.equals("SimpleJpaQuery")) {
            return "declared";
        }
        if (query.equals("NamedQuery")) {
            return "named";
        }
        return query.startsWith("StoredProcedure") ? "procedure" : OTHER;
    }

    private static boolean isReactive(Class<?> type) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            if (reactiveName(c.getName())) {
                return true;
            }
            for (Class<?> i : c.getInterfaces()) {
                if (isReactive(i)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean reactiveName(String name) {
        for (String prefix : REACTIVE_PACKAGES) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return PUBLISHER.equals(name);
    }
}
