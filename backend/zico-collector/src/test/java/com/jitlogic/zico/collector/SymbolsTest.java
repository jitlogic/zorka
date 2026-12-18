package com.jitlogic.zico.collector;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import java.util.List;
import org.junit.jupiter.api.Test;

class SymbolsTest {

    @Test
    void knownIdGivesItsName() {
        SymbolRegistry r = new SymbolRegistry();
        r.putSymbol(5, "foo");

        assertThat(Symbols.name(r, 5)).isEqualTo("foo");
    }

    @Test
    void unknownIdGivesPlaceholder() {
        assertThat(Symbols.name(new SymbolRegistry(), 42)).isEqualTo("<unknown:42>");
    }

    @Test
    void idRegisteredAsQuestionMarkPlaceholderIsUnknownToo() {
        SymbolRegistry r = new SymbolRegistry();
        r.putSymbol(7, "<?>");

        assertThat(Symbols.name(r, 7)).isEqualTo("<unknown:7>");
    }

    @Test
    void exceptionRendersClassMessageStackAndCause() {
        SymbolRegistry r = new SymbolRegistry();
        r.putSymbol(1, "java.lang.IllegalStateException");
        r.putSymbol(2, "com.example.Foo");
        r.putSymbol(3, "bar");
        r.putSymbol(4, "Foo.java");
        ExceptionInfo cause = new ExceptionInfo("java.io.IOException", "disk", List.of(), null);

        ExceptionInfo e = Symbols.exception(r, 1, "boom",
                List.of(new int[] {2, 3, 4, 42}, new int[] {2, 9, 4, 7}), cause);

        assertThat(e.className()).isEqualTo("java.lang.IllegalStateException");
        assertThat(e.message()).isEqualTo("boom");
        assertThat(e.stack()).containsExactly("com.example.Foo.bar (Foo.java:42)",
                "com.example.Foo.<unknown:9> (Foo.java:7)");
        assertThat(e.cause()).isSameAs(cause);
    }

    @Test
    void exceptionWithUnknownClassAndNullStack() {
        ExceptionInfo e = Symbols.exception(new SymbolRegistry(), 11, null, null, null);

        assertThat(e.className()).isEqualTo("<unknown:11>");
        assertThat(e.stack()).isEmpty();
    }
}
