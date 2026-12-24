package com.jitlogic.zico.collector;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ErrorRuleTest {

    @Test
    void exceptionWithoutFlagsIsAnError() {
        assertThat(ErrorRule.inError(0, true, false)).isTrue();
    }

    @Test
    void errorMarkWithSentMarkOnSpanRootIsAnError() {
        assertThat(ErrorRule.inError(0x3000, false, true)).isTrue();
    }

    @Test
    void errorMarkWithSentMarkOnNonRootMethodCallIsNotAnError() {
        assertThat(ErrorRule.inError(0x3000, false, false)).isFalse();
    }

    @Test
    void errorMarkWithoutSentMarkIsAnErrorOnAnyMethodCall() {
        assertThat(ErrorRule.inError(0x1000, false, false)).isTrue();
    }

    @Test
    void streamingErrorBitWithoutSentMarkIsAnError() {
        assertThat(ErrorRule.inError(0x08, false, false)).isTrue();
    }

    @Test
    void streamingErrorBitWithSentMarkIsIgnored() {
        assertThat(ErrorRule.inError(0x2108, false, true)).isFalse();
    }

    @Test
    void noFlagsAndNoExceptionIsNotAnError() {
        assertThat(ErrorRule.inError(0, false, true)).isFalse();
    }

    @Test
    void expectedExceptionOfTheMethodCallThatBeginsASentSpanIsNotAnError() {
        assertThat(ErrorRule.inError(0x6108, true, true)).isFalse();
    }

    @Test
    void expectedExceptionOfAShortNestedSpanIsNotAnError() {
        // never sent on its own: no SENT_MARK, and 0x08 is DROP_INTERIM of the Local Tracer
        assertThat(ErrorRule.inError(0x4108, true, true)).isFalse();
    }

    @Test
    void otherMethodCallsOfASpanWithAnExpectedExceptionAreJudgedByTheirOwn() {
        assertThat(ErrorRule.inError(0x6108, true, false)).isTrue();
        assertThat(ErrorRule.inError(0x4108, true, false)).isTrue();
        assertThat(ErrorRule.inError(0x4108, false, false)).isFalse();
    }

    @Test
    void errorMarkCountsNextToAnExpectedException() {
        assertThat(ErrorRule.inError(0x7108, true, true)).isTrue();
        assertThat(ErrorRule.inError(0x5108, true, true)).isTrue();
        assertThat(ErrorRule.inError(0x5108, false, false)).isFalse();
    }
}
