package kotlin.jvm.functions;

/** Fake of the Kotlin runtime's function type; a {@code suspend () -> T} block is compiled to it. */
public interface Function1 {

    Object invoke(Object p1);
}
