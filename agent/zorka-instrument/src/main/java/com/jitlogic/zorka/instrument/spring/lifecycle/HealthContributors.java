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
package com.jitlogic.zorka.instrument.spring.lifecycle;

import com.jitlogic.zorka.api.Dyn;

import java.lang.reflect.Proxy;

/**
 * The label of a health contributor, derived from its class and so bounded by the classes of the application: the
 * simple name without a proxy suffix and without a trailing {@code HealthIndicator}, first letter lower case
 * ({@code DiskSpaceHealthIndicator} is {@code diskSpace}). An anonymous class has the name of the class around it.
 * Boot's adapters of reactive indicators have the label of the indicator they wrap, and a JDK proxy of Spring's AOP
 * that of its target.
 */
final class HealthContributors {

    private static final String SUFFIX = "HealthIndicator";
    /** Boot 4: the indicator is in {@code delegate}. */
    private static final String ADAPTER = "org.springframework.boot.health.contributor.ReactiveHealthIndicatorAdapter";
    /** Boot 3: anonymous classes, which capture the indicator. */
    private static final String ADAPTERS = "org.springframework.boot.actuate.autoconfigure.health."
        + "HealthEndpointConfiguration$AdaptedReactiveHealthContributors$";
    /** A JDK proxy without a known target: its class name has a number that changes from run to run. */
    private static final String PROXY = "proxy";

    private final Dyn dyn;

    HealthContributors(Dyn dyn) {
        this.dyn = dyn;
    }

    /** @return the label; null for null */
    String label(Object contributor) {
        if (contributor == null) {
            return null;
        }
        Object indicator = target(contributor);
        String type = indicator.getClass().getName();
        Object adapted = null;
        if (ADAPTER.equals(type)) {
            adapted = dyn.field(indicator, "delegate");
        } else if (type.startsWith(ADAPTERS)) {
            adapted = dyn.field(indicator, "val$indicator");
        }
        if (adapted != null) {
            indicator = target(adapted);
        }
        return Proxy.isProxyClass(indicator.getClass()) ? PROXY : name(indicator.getClass().getName());
    }

    /**
     * @return what a JDK proxy of Spring's AOP stands for, as far as it can be read; any other object as it is.
     * Only fields are read: {@code getTarget()} of a target source may create an object.
     */
    private Object target(Object o) {
        Object target = o;
        // bounded, so that no arrangement of proxies can hold up the application
        for (int depth = 0; depth < 8 && Proxy.isProxyClass(target.getClass()); depth++) {
            Object next = dyn.get(Proxy.getInvocationHandler(target), ".advised", ".targetSource", ".target");
            if (next == null) {
                break;
            }
            target = next;
        }
        return target;
    }

    private static String name(String type) {
        String name = type.substring(type.lastIndexOf('.') + 1);
        int proxy = name.indexOf("$$");
        if (proxy > 0) {
            name = name.substring(0, proxy);
        }
        // the last part of a nested name that is no number
        int end = name.length();
        while (end > 0) {
            int start = name.lastIndexOf('$', end - 1) + 1;
            if (!number(name, start, end)) {
                name = name.substring(start, end);
                break;
            }
            end = start - 1;
        }
        if (name.length() > SUFFIX.length() && name.endsWith(SUFFIX)) {
            name = name.substring(0, name.length() - SUFFIX.length());
        }
        return Character.toLowerCase(name.charAt(0)) + name.substring(1);
    }

    /** @return true for an empty part and a part of digits only */
    private static boolean number(String s, int start, int end) {
        for (int i = start; i < end; i++) {
            if (s.charAt(i) < '0' || s.charAt(i) > '9') {
                return false;
            }
        }
        return true;
    }
}
