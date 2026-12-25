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

package com.jitlogic.zorka.core.test.dyn;

import com.jitlogic.zorka.api.DynView;
import com.jitlogic.zorka.core.dyn.DynImpl;
import com.jitlogic.zorka.core.test.dyn.GlueFixtures.AppType;
import com.jitlogic.zorka.core.test.dyn.GlueFixtures.Dog;
import com.jitlogic.zorka.core.test.dyn.GlueFixtures.PublicBase;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.Assert.*;

/**
 * Handles of {@code Dyn.view}, {@code Dyn.fieldView} and {@code Dyn.pathView}: they answer as {@code as},
 * {@code field} and {@code get} do, whatever classes come in turn.
 */
public class DynViewUnitTest {

    /** More calls than a handle ever moves its cache for. */
    private static final int MANY = 100;

    private final List<String> warnings = Collections.synchronizedList(new ArrayList<String>());

    private final DynImpl dyn = new DynImpl(warnings::add);

    /** Not a subtype of anything the receivers implement, unless said so. */
    public interface Label {
        String name();
    }

    public static class Implementing implements Label {
        public String name() {
            return "implementing";
        }
    }

    public interface Partial {
        String name();

        String missing();
    }

    public interface Owning {
        Label pet();
    }

    /** {@code pet()} is of another class on every call: two application classes and one implementing {@link Label}. */
    public static class Kennel {
        private final Object[] pets = {new Dog(), new AppType("cat"), new Implementing(), null};
        private int next;

        public Object pet() {
            return pets[next++ % pets.length];
        }
    }

    static class Titled {
        private final String title;

        Titled(String title) {
            this.title = title;
        }
    }

    static class OtherTitled {
        private final Object title = 7;
    }

    public static class Shelf {
        private final Object book;

        Shelf(Object book) {
            this.book = book;
        }

        public Object getBook() {
            return book;
        }

        public Object getTorn() {
            throw new IllegalStateException("torn");
        }
    }

    private void assertWarnings(int expected) {
        assertEquals(warnings.toString(), expected, warnings.size());
    }

    // ---- view -------------------------------------------------------------------------------------------------

    @Test
    public void testNullGivesNull() {
        DynView<Label> view = dyn.view(Label.class);

        assertNull(view.of(null));
        view.of(new Dog());
        assertNull(view.of(null));
        assertWarnings(0);
    }

    @Test
    public void testObjectImplementingTheInterfaceIsReturnedAsIs() {
        DynView<Label> view = dyn.view(Label.class);
        Implementing obj = new Implementing();

        assertSame(obj, view.of(obj));
        assertEquals("rex", view.of(new Dog()).name());
        assertSame(obj, view.of(obj));
        assertWarnings(0);
    }

    @Test
    public void testViewIsTheGlueOfAs() {
        DynView<Label> view = dyn.view(Label.class);

        Label first = view.of(new AppType("first"));
        Label second = view.of(new AppType("second"));

        assertEquals("first", first.name());
        assertEquals("second", second.name());
        assertFalse(Proxy.isProxyClass(first.getClass()));
        assertSame(dyn.as(Label.class, new AppType("third")).getClass(), first.getClass());
        assertSame(first.getClass(), second.getClass());
        assertWarnings(0);
    }

    @Test
    public void testViewWithoutGlueIsAProxy() {
        DynView<Label> view = new DynImpl(warnings::add, false).view(Label.class);

        for (String name : new String[]{"first", "second"}) {
            Label label = view.of(new AppType(name));
            assertTrue(Proxy.isProxyClass(label.getClass()));
            assertEquals(name, label.name());
        }
        assertWarnings(0);
    }

    @Test
    public void testMissingMethodIsReportedOnceByAllHandlesAndAs() {
        DynView<Partial> one = dyn.view(Partial.class);
        DynView<Partial> two = dyn.view(Partial.class);

        for (int i = 0; i < 3; i++) {
            assertNull(one.of(new Dog()).missing());
            assertNull(two.of(new Dog()).missing());
            assertNull(dyn.as(Partial.class, new Dog()).missing());
        }
        assertEquals("rex", one.of(new Dog()).name());
        assertWarnings(1);
        assertTrue(warnings.toString(), warnings.get(0).contains("missing"));
    }

    @Test
    public void testBadInterfaceFailsWhenTheHandleIsMade() {
        assertRejected(DynFixtures.hiddenInterface(), "not public");
        assertRejected(ArrayList.class, "not an interface");
        assertRejected(DynFixtures.ByParam.class, "take");
        assertRejected(DynFixtures.ByReturn.class, "owner");
        assertWarnings(0);
    }

    private void assertRejected(Class<?> iface, String reason) {
        try {
            dyn.view(iface);
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(reason));
            return;
        }
        fail(iface + " is accepted");
    }

    @Test
    public void testAlternatingReceiverClassesGetTheirOwnViews() {
        DynView<Label> view = dyn.view(Label.class);

        for (int i = 0; i < MANY; i++) {
            assertEquals("rex", view.of(new Dog()).name());
            assertEquals("cat" + i, view.of(new AppType("cat" + i)).name());
        }
        // a class first seen when the cache no longer moves
        assertEquals("base", view.of(new PublicBase()).name());
        assertEquals("rex", view.of(new Dog()).name());
        assertWarnings(0);
    }

    @Test
    public void testThreadsWithDifferentClassesShareAHandle() throws Exception {
        final DynView<Label> view = dyn.view(Label.class);
        final DynView<Object> title = dyn.fieldView("title");
        int threads = 8;
        final CountDownLatch start = new CountDownLatch(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> done = new ArrayList<Future<?>>();
            for (int t = 0; t < threads; t++) {
                final int id = t;
                done.add(pool.submit(() -> {
                    start.countDown();
                    start.await();
                    for (int i = 0; i < 20000; i++) {
                        if ((i + id) % 2 == 0) {
                            assertEquals("rex", view.of(new Dog()).name());
                            assertEquals("t" + id, title.of(new Titled("t" + id)));
                        } else {
                            assertEquals("n" + id, view.of(new AppType("n" + id)).name());
                            assertEquals(7, title.of(new OtherTitled()));
                        }
                    }
                    return null;
                }));
            }
            for (Future<?> f : done) {
                f.get();
            }
        } finally {
            pool.shutdownNow();
        }
        assertWarnings(0);
    }

    @Test
    public void testInterfaceResultsOfSeveralClassesInTurn() {
        Owning kennel = dyn.view(Owning.class).of(new Kennel());

        for (int i = 0; i < MANY; i++) {
            assertEquals("rex", kennel.pet().name());
            assertEquals("cat", kennel.pet().name());
            assertTrue(kennel.pet() instanceof Implementing);
            assertNull(kennel.pet());
        }
        assertWarnings(0);
    }

    // ---- fieldView --------------------------------------------------------------------------------------------

    @Test
    public void testFieldViewReadsTheField() {
        DynView<Object> title = dyn.fieldView("title");

        assertNull(title.of(null));
        for (int i = 0; i < MANY; i++) {
            assertEquals("t" + i, title.of(new Titled("t" + i)));
            assertEquals(7, title.of(new OtherTitled()));
        }
        assertNull(title.of(new Titled(null)));
        assertWarnings(0);
    }

    @Test
    public void testMissingFieldIsReportedOnceByAllHandlesAndField() {
        DynView<Object> one = dyn.fieldView("absent");
        DynView<Object> two = dyn.fieldView("absent");

        for (int i = 0; i < 3; i++) {
            assertNull(one.of(new Dog()));
            assertNull(two.of(new Dog()));
            assertNull(dyn.field(new Dog(), "absent"));
        }
        assertWarnings(1);
        assertTrue(warnings.toString(), warnings.get(0).contains("absent"));
        assertNull(dyn.fieldView(null).of(new Dog()));
        assertWarnings(1);
    }

    // ---- pathView ---------------------------------------------------------------------------------------------

    @Test
    public void testPathViewFollowsThePath() {
        DynView<Object> title = dyn.pathView("book", "title");

        for (int i = 0; i < MANY; i++) {
            assertEquals("t" + i, title.of(new Shelf(new Titled("t" + i)))); // a getter, then a field
            assertEquals(7, title.of(new Shelf(new OtherTitled())));
            assertEquals("map", title.of(new Shelf(Collections.singletonMap("title", "map"))));
        }
        assertWarnings(0);
    }

    @Test
    public void testMissesOfAPathViewAreSilentAsOfGet() {
        Object[] objects = {null, new Shelf(null), new Shelf(new Dog()), new Dog()};
        for (String[] path : new String[][]{{"book", "title"}, {"absent"}, {"torn"}, {"torn", "title"}, {"absent()"}}) {
            DynView<Object> view = dyn.pathView(path);
            for (int i = 0; i < 3; i++) {
                for (Object obj : objects) {
                    assertEquals(dyn.get(obj, path), view.of(obj));
                }
            }
        }
        assertNull(dyn.pathView("book", "title").of(new Shelf(new Dog())));
        assertWarnings(0);
    }

    @Test
    public void testPathViewWithoutAPathGivesTheObject() {
        Object obj = new Dog();

        assertSame(obj, dyn.pathView().of(obj));
        assertSame(obj, dyn.pathView((String[]) null).of(obj));
        assertNull(dyn.pathView((String[]) null).of(null));
    }
}
