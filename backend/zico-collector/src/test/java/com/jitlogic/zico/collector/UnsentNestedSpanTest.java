package com.jitlogic.zico.collector;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.extract.CallTrees;
import com.jitlogic.zorka.common.http.HttpException;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A nested Span whose own chunk the agent's output lost is stored from the chunk of a Span around it, and never twice.
 * {@code root} calls {@code a}, long enough to be sent on its own, which calls {@code b}, too short for that.
 */
@Timeout(30)
class UnsentNestedSpanTest {

    private static final long MS = LocalTracerSupport.MS;

    /** Minimum trace time no Span of these tests reaches. */
    private static final long TOO_LONG = 500 * MS;

    private Agent agent;

    @AfterEach
    void stopOutput() {
        if (agent != null) {
            agent.output.stop();
        }
    }

    /** What becomes of one trc request. */
    private interface Fate {
        HttpMessage of(HttpMessage request, Agent agent);
    }

    /** The Local Tracer and its output; the first trc requests meet the given fates, all others reach zico. */
    private static final class Agent extends LocalTracerSupport {
        private final Fate[] fates;
        private int trcs;

        Agent(int qlen, int retries, Fate... fates) {
            super(Map.of("http.qlen", "" + qlen, "http.retries", "" + retries, "http.retry.time", "1"));
            this.fates = fates;
        }

        @Override
        HttpMessage exchange(HttpMessage request) {
            return request.getUri().endsWith("/submit/trc") && trcs < fates.length
                    ? fates[trcs++].of(request, this) : deliver(request);
        }

        HttpMessage deliver(HttpMessage request) {
            return super.exchange(request);
        }

        void single(String method) {
            enterSpan(method, MS, 0);
            tracer.traceReturn(2 * MS);
        }

        void aWithB() {
            enterSpan("a", 11 * MS, 0);
            enterSpan("b", 12 * MS, TOO_LONG);
            tracer.traceReturn(20 * MS);
            tracer.traceReturn(30 * MS);
        }

        void rootWithAAndB() {
            enterSpan("root", 10 * MS, 0);
            aWithB();
            tracer.traceReturn(40 * MS);
        }

        List<String> stored() {
            return store.spans().stream().map(Span::method).toList();
        }

        void assertParent(String child, String parent) {
            assertThat(span(child).parentId()).as("parent of %s", child).isEqualTo(span(parent).spanId());
        }
    }

    private static Fate reply(int status) {
        return (request, agent) -> HttpMessage.RESP(status, "");
    }

    private static Fate notConnected() {
        return (request, agent) -> {
            throw new HttpException("Cannot connect");
        };
    }

    private static Fate replyLost() {
        return (request, agent) -> {
            request.countSend(); // as HttpClient does
            agent.deliver(request);
            throw new HttpException("Error executing HTTP call");
        };
    }

    /** zico handled the request, but a proxy answered in its place. */
    private static Fate replyLostBehindAProxy(int status) {
        return (request, agent) -> {
            agent.deliver(request);
            return HttpMessage.RESP(status, "");
        };
    }

    private Agent agent(int qlen, int retries, Fate... fates) {
        agent = new Agent(qlen, retries, fates);
        return agent;
    }

    private void assertAllStoredOnce() {
        assertThat(agent.stored()).containsExactly("b", "a", "root");
        agent.assertParent("b", "a");
        agent.assertParent("a", "root");
    }

    /** An agent whose output thread hangs in a request and whose queue is full. */
    private Agent agentWithFullQueue(CountDownLatch zicoAnswers) throws Exception {
        CountDownLatch busy = new CountDownLatch(1);
        Agent a = agent(1, 0, (request, agent) -> {
            busy.countDown();
            try {
                zicoAnswers.await();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            return agent.deliver(request);
        });
        a.output.start();
        a.single("sending");
        assertThat(busy.await(10, TimeUnit.SECONDS)).isTrue();
        a.single("queued");
        return a;
    }

    @Test
    void spanTheFullQueueRejectedIsStoredFromTheSpanAroundIt() throws Exception {
        CountDownLatch zicoAnswers = new CountDownLatch(1);
        Agent a = agentWithFullQueue(zicoAnswers);

        a.enterSpan("root", 10 * MS, 0);
        a.aWithB();
        zicoAnswers.countDown();
        a.output.drain(10_000);
        a.tracer.traceReturn(40 * MS);
        a.output.drain(10_000);

        assertThat(a.stored()).containsExactly("sending", "queued", "b", "a", "root");
        a.assertParent("b", "a");
        a.assertParent("a", "root");
    }

    @Test
    void rejectedSpanIsStoredFromTheInnermostSpanAroundItThatWasSent() throws Exception {
        CountDownLatch zicoAnswers = new CountDownLatch(1);
        Agent a = agentWithFullQueue(zicoAnswers);

        a.enterSpan("root", 9 * MS, 0);
        a.enterSpan("middle", 10 * MS, 0);
        a.aWithB();
        zicoAnswers.countDown();
        a.output.drain(10_000);
        a.tracer.traceReturn(40 * MS);
        a.output.drain(10_000);
        a.tracer.traceReturn(50 * MS);
        a.output.drain(10_000);

        assertThat(a.stored()).containsExactly("sending", "queued", "b", "a", "middle", "root");
        a.assertParent("a", "middle");
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 412, 500})
    void spanZicoRefusedIsStoredFromTheSpanAroundIt(int status) {
        agent(0, 1, reply(status), reply(status)).rootWithAAndB();
        assertAllStoredOnce();
    }

    @Test
    void spanThatNeverReachedZicoIsStoredFromTheSpanAroundIt() {
        agent(0, 1, notConnected(), notConnected()).rootWithAAndB();
        assertAllStoredOnce();
    }

    @Test
    void spanDroppedOnTheOutputThreadIsStoredFromTheSpanAroundItInTheQueue() {
        Agent a = agent(16, 1, notConnected(), notConnected());
        a.output.start();
        a.rootWithAAndB();
        a.output.drain(10_000);
        assertAllStoredOnce();
    }

    @Test
    void spanInsideADroppedSpanStaysWithItsOwnChunk() {
        // c is sent, then a, which holds it, is lost
        Agent a = agent(0, 0, (request, agent) -> agent.deliver(request), reply(500));
        a.enterSpan("root", 10 * MS, 0);
        a.enterSpan("a", 11 * MS, 0);
        a.enterSpan("c", 12 * MS, 0);
        a.tracer.traceReturn(13 * MS);
        a.tracer.traceReturn(20 * MS);
        a.tracer.traceReturn(30 * MS);
        assertThat(a.stored()).containsExactly("c", "a", "root");
    }

    @Test
    void spanWhoseReplyWasLostIsNotStoredAgain() {
        agent(0, 0, replyLost()).rootWithAAndB();
        assertThat(agent.stored()).containsExactly("b", "a", "root");
    }

    @ParameterizedTest
    @ValueSource(ints = {502, 503, 504})
    void spanAProxyAnsweredForIsNotStoredAgain(int status) {
        agent(0, 0, replyLostBehindAProxy(status)).rootWithAAndB();
        assertThat(agent.stored()).containsExactly("b", "a", "root");
    }

    @Test
    void spanWhoseFirstReplyWasLostIsNotStoredAgainWhenTheLastAttemptIsRefused() {
        agent(0, 2, replyLost(), reply(500), notConnected()).rootWithAAndB();
        assertThat(agent.stored()).containsExactly("b", "a", "root");
    }

    @Test
    void spanOnlyAnotherOutputRejectedIsStoredOnce() {
        Agent a = agent(0, 0);
        LTracer outputs = new LTracer(null, a.symbols, null);
        outputs.addOutput(a.output);
        outputs.addOutput((SymbolicRecord record) -> false);
        a.tracer = new LTraceHandler(outputs, a.symbols, null);
        a.rootWithAAndB();
        assertThat(a.stored()).containsExactly("b", "a", "root");
    }

    @Test
    void droppedSpanIsFailedOnlyWhenItFailed() {
        for (boolean fails : new boolean[] {false, true}) {
            Agent a = agent(0, 0, reply(500));
            Exception error = new IllegalStateException("out of stock");
            a.enterSpan("root", 10 * MS, 0);
            a.enterSpan("a", 11 * MS, 0);
            a.enter("call", 12 * MS);
            if (fails) {
                a.tracer.traceError(error, 20 * MS); // the exception is held by the call and leaves the Span
                a.tracer.traceError(error, 30 * MS);
            } else {
                a.tracer.traceReturn(20 * MS);
                a.tracer.traceReturn(30 * MS);
            }
            a.tracer.traceReturn(40 * MS);

            assertThat(a.stored()).containsExactly("a", "root");
            assertThat(a.span("a").error()).isEqualTo(fails);
            assertThat(a.span("root").error()).isFalse();
            assertThat(CallTrees.of(a.span("root")).children().get(0).error()).isEqualTo(fails);
        }
    }

    @Test
    void droppedSpanWithAnExpectedExceptionIsNotFailed() {
        Agent a = agent(0, 0, reply(500));
        a.enterSpan("root", 10 * MS, 0);
        a.enterSpan("a", 11 * MS, 0);
        a.tracer.markErrorExpected();
        a.tracer.traceError(new IllegalStateException("no such order"), 30 * MS);
        a.tracer.traceReturn(40 * MS);

        assertThat(a.stored()).containsExactly("a", "root");
        assertThat(a.span("a").error()).isFalse();
    }
}
