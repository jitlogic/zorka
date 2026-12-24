package kotlin.coroutines;

/** Fake of the Kotlin runtime's continuation: a {@code Throwable} stands for a failed {@code Result}. */
public interface Continuation {

    void resumeWith(Object result);
}
