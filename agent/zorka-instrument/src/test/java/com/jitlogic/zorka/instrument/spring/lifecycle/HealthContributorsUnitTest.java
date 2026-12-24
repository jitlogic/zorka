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

import com.jitlogic.zorka.core.dyn.DynImpl;
import org.junit.Test;
import org.springframework.boot.actuate.autoconfigure.health.HealthEndpointConfiguration;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.ReactiveHealthIndicator;
import org.springframework.boot.health.contributor.ReactiveHealthIndicatorAdapter;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;

/** The label of a health contributor: derived from its class, never from a bean name. */
public class HealthContributorsUnitTest {

    private final List<String> warnings = new ArrayList<String>();
    private final HealthContributors contributors = new HealthContributors(new DynImpl(warnings::add));

    private static final class DiskSpaceHealthIndicator {
    }

    private static final class DataSourceHealthIndicator {
    }

    private static final class PingHealthIndicator {
    }

    /** As a CGLIB proxy of {@code Toggle} is named. */
    private static final class Toggle$$SpringCGLIB$$0 {
    }

    private static final class ToggleHealthIndicator$$SpringCGLIB$$0 {
    }

    private static final class HealthIndicator {
    }

    private static final class Plain {
    }

    private static final class Checks {
        static Object anonymous() {
            return new Object() { };
        }
    }

    private static final class Outer {
        /** As a nested anonymous class is named: {@code Outer$1$2}. */
        static final class Nested$1$2 {
        }
    }

    private static final class Reactive implements ReactiveHealthIndicator {
        @Override
        public Health blockingHealth() {
            return null;
        }
    }

    private static final class CacheHealthIndicator implements ReactiveHealthIndicator {
        @Override
        public Health blockingHealth() {
            return null;
        }
    }

    private static final class MongoHealthIndicator
        implements org.springframework.boot.actuate.health.ReactiveHealthIndicator {
        @Override
        public org.springframework.boot.actuate.health.Health blockingHealth() {
            return null;
        }
    }

    /** The fields of Spring AOP by which the handler of its JDK proxies, {@code JdkDynamicAopProxy}, holds the target. */
    private static final class SpringHandler implements InvocationHandler {
        private final ProxyFactory advised = new ProxyFactory();

        SpringHandler(Object target) {
            advised.targetSource = new SingletonTargetSource(target);
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            return null;
        }
    }

    /** As in Spring, the field is in a superclass of what the handler holds. */
    private static class AdvisedSupport {
        Object targetSource;
    }

    private static final class ProxyFactory extends AdvisedSupport {
    }

    private static final class SingletonTargetSource {
        private final Object target;

        SingletonTargetSource(Object target) {
            this.target = target;
        }
    }

    /** A target source that has no target until asked for one, which the agent does not do. */
    private static final class PrototypeTargetSource {
        public Object getTarget() {
            throw new AssertionError("asked for a target");
        }
    }

    private static Object jdkProxy(InvocationHandler handler) {
        return Proxy.newProxyInstance(HealthContributorsUnitTest.class.getClassLoader(),
            new Class<?>[]{org.springframework.boot.health.contributor.HealthIndicator.class}, handler);
    }

    private void assertLabel(String expected, Object contributor) {
        assertEquals(contributor.getClass().getName(), expected, contributors.label(contributor));
    }

    @Test
    public void theSuffixIsStrippedAndTheFirstLetterLowered() {
        assertLabel("diskSpace", new DiskSpaceHealthIndicator());
        assertLabel("dataSource", new DataSourceHealthIndicator());
        assertLabel("ping", new PingHealthIndicator());
        assertLabel("plain", new Plain());
        assertLabel("healthIndicator", new HealthIndicator());
    }

    @Test
    public void aProxyHasTheNameOfItsClass() {
        assertLabel("toggle", new Toggle$$SpringCGLIB$$0());
        assertLabel("toggle", new ToggleHealthIndicator$$SpringCGLIB$$0());
    }

    @Test
    public void anAnonymousClassHasTheNameOfTheClassAroundIt() {
        Object anonymous = Checks.anonymous();
        assertEquals(Checks.class.getName() + "$1", anonymous.getClass().getName());
        assertLabel("checks", anonymous);
        assertLabel("nested", new Outer.Nested$1$2());
        assertLabel("healthContributorsUnitTest", new Object() { });
    }

    @Test
    public void theBoot4AdapterHasTheLabelOfTheAdaptedIndicator() {
        assertLabel("cache", new ReactiveHealthIndicatorAdapter(new CacheHealthIndicator()));
        assertLabel("reactive", new ReactiveHealthIndicatorAdapter(new Reactive()));
    }

    @Test
    public void theBoot3AdapterHasTheLabelOfTheAdaptedIndicator() throws Exception {
        Object adapter = HealthEndpointConfiguration.AdaptedReactiveHealthContributors.adapt(new MongoHealthIndicator());
        assertEquals("org.springframework.boot.actuate.autoconfigure.health.HealthEndpointConfiguration"
            + "$AdaptedReactiveHealthContributors$1", adapter.getClass().getName());
        adapter.getClass().getDeclaredField("val$indicator");

        assertLabel("mongo", adapter);
    }

    @Test
    public void anAdapterThatHoldsNoIndicatorKeepsItsOwnName() {
        assertLabel("adaptedReactiveHealthContributors",
            HealthEndpointConfiguration.AdaptedReactiveHealthContributors.empty());
        assertLabel("reactiveHealthIndicatorAdapter", new ReactiveHealthIndicatorAdapter(null));
    }

    /** The class of a JDK proxy is named by the order in which the JVM made its proxies: {@code jdk.proxy2.$Proxy9}. */
    @Test
    public void aJdkProxyOfSpringHasTheLabelOfItsTarget() {
        assertLabel("diskSpace", jdkProxy(new SpringHandler(new DiskSpaceHealthIndicator())));
        assertLabel("diskSpace", jdkProxy(new SpringHandler(jdkProxy(new SpringHandler(
            new DiskSpaceHealthIndicator())))));
        assertLabel("toggle", jdkProxy(new SpringHandler(new Toggle$$SpringCGLIB$$0())));
    }

    @Test
    public void anAdaptedIndicatorBehindAJdkProxyHasItsLabel() {
        Object reactive = Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[]{ReactiveHealthIndicator.class}, new SpringHandler(new CacheHealthIndicator()));
        assertLabel("cache", new ReactiveHealthIndicatorAdapter((ReactiveHealthIndicator) reactive));
        assertLabel("cache", jdkProxy(new SpringHandler(new ReactiveHealthIndicatorAdapter(
            new CacheHealthIndicator()))));
    }

    @Test
    public void aJdkProxyWithoutAKnownTargetHasAFixedLabel() {
        assertLabel("proxy", jdkProxy((proxy, method, args) -> null));
        SpringHandler prototype = new SpringHandler(null);
        prototype.advised.targetSource = new PrototypeTargetSource();
        assertLabel("proxy", jdkProxy(prototype));
        assertEquals("[]", warnings.toString());
    }

    @Test
    public void nothingHasNoLabel() {
        assertEquals(null, contributors.label(null));
        assertEquals("[]", warnings.toString());
    }
}
