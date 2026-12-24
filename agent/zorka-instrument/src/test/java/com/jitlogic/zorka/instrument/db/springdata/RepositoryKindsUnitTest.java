package com.jitlogic.zorka.instrument.db.springdata;

import com.jitlogic.zorka.core.dyn.DynImpl;
import io.reactivex.rxjava3.core.Flowable;
import io.smallrye.mutiny.Uni;
import kotlinx.coroutines.flow.Flow;
import org.junit.Test;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RepositoryKindsUnitTest {

    /** The fields of {@code RepositoryMethodInvoker} in Spring Data 4. */
    static class Invoker4 {
        private final Object returnedType;
        private final boolean suspendedDeclaredMethod;

        Invoker4(Object returnedType, boolean suspendedDeclaredMethod) {
            this.returnedType = returnedType;
            this.suspendedDeclaredMethod = suspendedDeclaredMethod;
        }
    }

    /** The fields of Spring Data 3, in the superclass of the real invokers. */
    static class Invoker3 {
        private final Class<?> returnedType;
        private final boolean suspendedDeclaredMethod;
        /** Gone in 4.x; says the opposite here, so that a test sees when it is read. */
        private final boolean returnsReactiveType;

        Invoker3(Class<?> returnedType, boolean suspendedDeclaredMethod, boolean returnsReactiveType) {
            this.returnedType = returnedType;
            this.suspendedDeclaredMethod = suspendedDeclaredMethod;
            this.returnsReactiveType = returnsReactiveType;
        }
    }

    static class QueryInvoker3 extends Invoker3 {
        QueryInvoker3(Class<?> returnedType, boolean suspended, boolean returnsReactiveType) {
            super(returnedType, suspended, returnsReactiveType);
        }
    }

    interface AppPublisher extends Publisher<String> {
    }

    abstract static class AppFlux extends Flux<String> implements AutoCloseable {
    }

    static class Item {
    }

    static class PartTreeJpaQuery {
    }

    static class PartTreeMongoQuery {
    }

    static class SimpleJpaQuery {
    }

    static class StringBasedJdbcQuery {
    }

    static class StringBasedAggregation {
    }

    static class NativeJpaQuery {
    }

    static class NamedQuery {
    }

    static class StoredProcedureJpaQuery {
    }

    static class ElasticsearchStringQuery {
    }

    private final RepositoryKinds kinds = new RepositoryKinds(DynImpl.instance());

    private void assertReactive(boolean expected, Class<?>... types) {
        for (Class<?> type : types) {
            assertEquals("4.x " + type, expected, kinds.reactive(new Invoker4(type, false)));
            assertEquals("3.x " + type, expected, kinds.reactive(new QueryInvoker3(type, false, !expected)));
        }
    }

    @Test
    public void reactiveReturnTypesAreReactive() {
        assertReactive(true, Publisher.class, Mono.class, Flux.class, AppPublisher.class, AppFlux.class,
            Flowable.class, Flow.class, Uni.class);
    }

    @Test
    public void otherReturnTypesAreNot() {
        assertReactive(false, List.class, Optional.class, Item.class, Stream.class, Object.class, void.class, int.class);
    }

    @Test
    public void suspendMethodsAreReactive() {
        assertTrue(kinds.reactive(new Invoker4(Object.class, true)));
        assertTrue(kinds.reactive(new QueryInvoker3(Item.class, true, false)));
    }

    @Test
    public void whatCannotBeReadIsNotReactive() {
        assertFalse(kinds.reactive(null));
        assertFalse(kinds.reactive(new Object()));
        assertFalse(kinds.reactive(new Invoker4(null, false)));
        assertFalse(kinds.reactive(new Invoker4("reactor.core.publisher.Mono", false)));
    }

    @Test
    public void theKindOfAQueryIsInItsClassName() {
        assertEquals("derived", kinds.queryKind(new PartTreeJpaQuery()));
        assertEquals("derived", kinds.queryKind(new PartTreeMongoQuery()));
        assertEquals("declared", kinds.queryKind(new SimpleJpaQuery()));
        assertEquals("declared", kinds.queryKind(new StringBasedJdbcQuery()));
        assertEquals("declared", kinds.queryKind(new StringBasedAggregation()));
        assertEquals("native", kinds.queryKind(new NativeJpaQuery()));
        assertEquals("named", kinds.queryKind(new NamedQuery()));
        assertEquals("procedure", kinds.queryKind(new StoredProcedureJpaQuery()));
        assertEquals("other", kinds.queryKind(new ElasticsearchStringQuery()));
        assertEquals("other", kinds.queryKind(new Object() { }));
        assertEquals("other", kinds.queryKind(null));
    }

    @Test
    public void onlyTheFragmentInvokerIsAFragment() {
        assertFalse(kinds.fragment(null));
        assertFalse(kinds.fragment(new Invoker4(List.class, false)));
    }
}
