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

package com.jitlogic.zorka.api;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The tracer DSL: processors that start traces and attach attributes to them, usable in the stages of a
 * {@link SpyDefinition}, and the calls a processor of your own makes at run time.
 */
public interface Tracer {

    // Trace flags

    /** Trace flag: submit the trace. */
    int SUBMIT_TRACE = 0x02;
    /** Trace flag: the trace has an error. */
    int ERROR_MARK = 0x1000;

    // Span kinds

    /** Span kind: client request. */
    int DFK_CLIENT = 0x100000;
    /** Span kind: server request handling. */
    int DFK_SERVER = 0x200000;
    /** Span kind: message send. */
    int DFK_PRODUCER = 0x300000;
    /** Span kind: message receive and handling. */
    int DFK_CONSUMER = 0x400000;
    /** Span kind: job. */
    int DFK_JOB = 0x500000;
    /** Span kind: component. */
    int DFK_COMPONENT = 0x700000;

    // Context propagation

    /** Prefix of header names carrying baggage in the Uber trace context. */
    String DH_UBER_CTX = "uberctx-";

    /** Names of the headers that carry trace context (B3, Uber, W3C), in lower case. */
    Set<String> CTX_HEADERS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            "x-b3-traceid", "x-b3-spanid", "x-b3-parentspanid", "x-b3-flags", "x-b3-sampled", "b3",
            "uber-trace-id", "traceparent", "tracestate")));

    // Attribute processing flags of procAttr

    /** {@link #procAttr}: the value is a map; keep its values as they are. */
    int PA_MAP_OF_ANY = 0x0001;
    /** {@link #procAttr}: the value is a map of lists; keep the first element of each list. */
    int PA_MAP_OF_LISTS_1 = 0x0002;

    // Processors

    /** Attaches the record field {@code srcField} to the current trace as attribute {@code attrName}. */
    SpyProcessor attr(String attrName, String srcField);

    /** Starts a trace named {@code name}. */
    SpyProcessor begin(String name);

    /** Starts a trace named {@code name}, kept only when it takes at least {@code minimumTraceTime} milliseconds. */
    SpyProcessor begin(String name, long minimumTraceTime);

    /**
     * Copies name/value entries of an application object (parameter maps, headers, cookies, JMS properties) into
     * trace attributes, as {@code spec} describes.
     */
    SpyProcessor copyAttrs(AttrCopy spec);

    /** Reads the distributed trace context from the incoming headers in the record; {@code defFlags} are the flags of a context started here, {@code addFlags} are added to the flags. */
    SpyProcessor dtraceInput(int defFlags, int addFlags);

    /**
     * Writes the distributed trace context of the current trace to the outgoing headers; {@code delFlags} are removed from and {@code addFlags} added to its flags.
     *
     * @deprecated writes into the record and overwrites headers the application set; use {@link #injectContext}
     */
    @Deprecated
    SpyProcessor dtraceOutput(int delFlags, int addFlags);

    /**
     * Passes the record on when the calling thread is inside a trace of any Trace Type (a Span begun on it, a
     * resumed hand-off child included), and stops the chain (returns {@code null}) otherwise. An Async Span that is
     * open elsewhere does not count. With the streaming tracer it checks the trace the thread's stack is in.
     *
     * @since 1.1
     */
    SpyProcessor ifInTrace();

    /**
     * Direct-call form of {@link #ifInTrace}.
     *
     * @return true when the calling thread is inside a trace of any Trace Type
     * @since 1.1
     */
    boolean inTrace();

    /**
     * Makes the context of an outbound call (a child of the current Span's context, with a new span id) and writes it
     * into the carrier in record field {@code carrierField}, in the headers of the {@code tracer.propagation} mode;
     * sets the {@code span.kind} attribute. Nothing happens without a current Span.
     * <p>
     * When no context is found above the current Span, it gets a context of its own, in the
     * {@code tracer.propagation} mode (or the one it has already). A lone root Span gets new trace and span ids. A
     * Span nested in Spans that have no context yet first gives them contexts, outermost first, and joins their trace
     * with the nearest of them as its parent. The context is written as it is, so the receiver's parent is this
     * Span, as it is for a Span nested in another one. This makes a synchronous publish Span that can be a root, or
     * sit in a context-less Span, usable as the producer side of a message.
     * <p>
     * A carrier that already has a trace context (any of {@code traceparent}, {@code b3}, {@code x-b3-traceid},
     * {@code uber-trace-id}) is left as it is: its trace and span ids become a link of the current Span. A carrier
     * that cannot be read or written (read-only headers, a message already sent) is skipped without an exception.
     *
     * @param spanKind     {@link #DFK_CLIENT} or {@link #DFK_PRODUCER}; with a {@code null} carrier also
     *                     {@link #DFK_COMPONENT} for an internal Span, and {@link #DFK_SERVER} for a server Span that
     *                     reads no context from its request
     * @param carrierField record field holding the carrier; {@code null} makes the context and {@code span.kind}
     *                     only, with no carrier
     * @param access       reads and writes the carrier's headers
     * @since 1.1
     */
    SpyProcessor injectContext(int spanKind, String carrierField, CarrierAccess access);

    /**
     * Reads the trace context of the carrier in record field {@code carrierField} and adds its trace and span ids as a
     * link of the current Span; a {@link java.util.Collection} or an array in the field gives one link per element
     * (batch listeners). A carrier without a parseable context adds nothing. At most 16 links are kept per Span; the
     * rest are counted in {@code zorka.links.dropped}.
     *
     * @since 1.1
     */
    SpyProcessor linkFrom(String carrierField, CarrierAccess access);

    /** Excludes methods matching the patterns from tracing. */
    void exclude(String... matchers);

    /**
     * Decides about submitting or dropping the current trace from a record field: a value in {@code yes} submits,
     * a value in {@code no} drops, a value in {@code maybe} leaves the decision as it is; any other value
     * decides as {@code defval} (null: no decision).
     */
    SpyProcessor filterBy(String srcField, Boolean defval, Set<?> yes, Set<?> no, Set<?> maybe);

    /** Sets trace flags of the current trace. */
    SpyProcessor flags(int flags);

    /** Attaches a formatted string as trace attribute {@code attrName}; {@code ${field}} references the record. */
    SpyProcessor formatAttr(String attrName, String srcFormat);

    /**
     * Attaches several attributes: the constant ones of {@code cattrs} (name to format), and the record fields
     * named in {@code eattrs}.
     */
    SpyProcessor formatAttrs(Map<String, String> cattrs, String... eattrs);

    /** Marks the current trace as erroneous (flags {@link #SUBMIT_TRACE} and {@link #ERROR_MARK}). */
    SpyProcessor markError();

    /**
     * Attaches attributes from a record field holding a map or a list, as {@code flags} (the {@code PA_*}
     * constants) tell.
     *
     * @param flags  how to process the value
     * @param prefix attribute name prefix
     * @param src    record field
     * @param path   path into the field value
     */
    SpyProcessor procAttr(int flags, String prefix, String src, String... path);

    /** Sets flags of the trace named {@code traceName} when the processor runs. */
    SpyProcessor traceFlags(String traceName, int flags);

    /**
     * Begins an Async Span: a Span that another thread ends, with timing, attributes and an error but no calls, kept
     * under the object in record field {@code keyField}. It is a child of the Span the Probe's thread is in (a Root
     * Span when there is none) and is shown as a Span of Trace Type {@code traceType} for the Probe's method. A
     * null key does nothing; so does a key that already has an open Async Span (the first begin wins).
     * Nothing of the application is wrapped or replaced.
     *
     * @since 1.1
     */
    SpyProcessor asyncBegin(String traceType, String keyField);

    /**
     * Like {@link #asyncBegin}, with the parent taken from the object in record field {@code contextKeyField}: when it
     * is bound by {@link #handOff} or holds an open Async Span, the new Span is a child of that context and belongs to
     * its trace, whatever trace the Probe's thread is in. For work that a pool runs on a thread of another request.
     * When the context key is null, not bound or expired, it is {@link #asyncBegin}. The binding stays.
     *
     * @since 1.1
     */
    SpyProcessor asyncBeginIn(String traceType, String keyField, String contextKeyField);

    /**
     * Sets attribute {@code attrName} of the open Async Span of the object in {@code keyField} to the value of
     * record field {@code srcField}; works on any thread, and does nothing for a null key or value or without an
     * open Async Span.
     *
     * @since 1.1
     */
    SpyProcessor asyncAttr(String keyField, String attrName, String srcField);

    /**
     * Ends the open Async Span of the object in {@code keyField}, on any thread. The error comes from record field
     * {@code errorField}: when it is null, or its value is null or {@code Boolean.FALSE}, there is no error; a
     * {@code Throwable} is an error with a recorded exception; any other value is an error.
     * <p>
     * When the call ended an open Async Span with an error, the record is also marked as an error
     * ({@link Spy#markError()}), and for a {@code Throwable} with {@link Spy#ERROR_TYPE} still unset that field gets
     * the class name of the error. For an error that is not a {@code Throwable} the field is left to the Probe
     * ({@code callStats} uses {@code _OTHER} without it). A {@code callStats} on {@link #ASYNC_DURATION} later in the
     * chain then counts each Async Span once, with its error.
     *
     * @since 1.1
     */
    SpyProcessor asyncEnd(String keyField, String errorField);

    /**
     * Record field set by {@link #asyncEnd} to the duration of the Async Span it ended ({@code Long}, nanoseconds).
     * It is set only when the call ended an open Async Span, so a {@code callStats} after {@code asyncEnd} counts
     * each Span once and a late duplicate terminal event counts nothing. A {@code callStats} for it sees the Span's
     * error as {@link #asyncEnd} describes.
     *
     * @since 1.1
     */
    String ASYNC_DURATION = "ASYNC_DURATION";

    /**
     * On the return or error path of the method whose frame began a Span: when that Span ends it is neither
     * submitted nor dropped but becomes the open Async Span of the object in {@code keyField}, with its Call Tree,
     * attributes, ids and trace group; {@link #asyncAttr}, {@link #asyncEnd} and {@link #resume} then work on it
     * from any thread. Nothing happens for a null key, when no Span was begun on the Probe's method frame, or when
     * the key has an open Async Span already: the Span then ends as usual.
     *
     * @since 1.1
     */
    SpyProcessor asyncDetach(String keyField);

    /**
     * Like {@link #asyncBegin}, for an inbound call: when the Probe's thread is in no Span, the Async Span is a Root
     * Span that continues the trace context of the carrier in record field {@code carrierField} ({@code traceparent}
     * with {@code tracestate}, {@code b3}, {@code x-b3-*}, {@code uber-trace-id}): the carrier's trace id, its span
     * id as parent and a new span id. Without a parseable context it begins a new trace. Inside a Span it is a child
     * of that Span, and a parseable carrier context becomes a link. The Span gets {@code span.kind=server}. A carrier
     * that cannot be read counts as one without a context.
     *
     * @since 1.1
     */
    SpyProcessor asyncBeginFrom(String traceType, String keyField, String carrierField, CarrierAccess access);

    /**
     * Like {@link #asyncBeginFrom(String, String, String, CarrierAccess)} with the kind of the Span given: it is the
     * value of {@code span.kind} and of the kind in the Span's context (the Zipkin output reads it there), also for
     * a Span begun inside another Span. Messaging receive and process Spans use {@link #DFK_CONSUMER}; the
     * four-argument form is {@link #DFK_SERVER}.
     *
     * @param spanKind {@link #DFK_SERVER}, {@link #DFK_CONSUMER} or another {@code DFK_*} kind
     * @since 1.1
     */
    SpyProcessor asyncBeginFrom(String traceType, String keyField, String carrierField, CarrierAccess access,
                                int spanKind);

    /**
     * Writes the trace context of the open Async Span of the object in {@code keyField} (its own trace and span id)
     * into the carrier in record field {@code carrierField}, with the rules of {@link #injectContext}: a header the
     * application set is never overwritten, an existing trace context becomes a link of the Async Span, and a
     * carrier that cannot be written is skipped. Sets {@code span.kind} of the Async Span. Does nothing without an
     * open Async Span.
     *
     * @param spanKind {@link #DFK_CLIENT} or {@link #DFK_PRODUCER}
     * @since 1.1
     */
    SpyProcessor asyncInject(String keyField, int spanKind, String carrierField, CarrierAccess access);

    /**
     * Copies attribute {@code attrName} of the open Async Span of the object in {@code keyField} into record field
     * {@code dstField}; sets nothing without an open Async Span or without the attribute. Between {@link #asyncDetach}
     * and the return of its method it sees the attributes the Span had at the detach and those set through the key
     * since, not ones the thread sets after the detach.
     *
     * @since 1.1
     */
    SpyProcessor asyncGet(String keyField, String attrName, String dstField);

    /**
     * Moves the open Async Span (or context hand-off) of the object in {@code oldKeyField} to the object in
     * {@code newKeyField}, keeping its timing, attributes and context. Does nothing when the old key has none, when
     * the new key has one already, or when either key is null.
     *
     * @since 1.1
     */
    SpyProcessor asyncRekey(String oldKeyField, String newKeyField);

    // Calls from processors of your own

    /** Attaches an attribute to the current trace. */
    void newAttr(String attrName, Object value);

    /**
     * Id of an attribute name for {@link #newAttrById}. A processor whose names are fixed asks once, when it is built,
     * and saves the lookup of the name on every call. The id is valid only for the {@code Tracer} that gave it.
     *
     * @return the id, 0 for a null name
     * @since 1.2
     */
    int attrId(String attrName);

    /**
     * {@link #newAttr} with the attribute given by its {@link #attrId}.
     *
     * @since 1.2
     */
    void newAttrById(int attrId, Object value);

    /**
     * Adds a link to the current Span: a reference to a Span of another trace (a message producer, a batch member).
     * Ignored without a current Span, and for a null or empty id.
     *
     * @param traceId hex trace id (16 or 32 digits)
     * @param spanId  hex span id (16 digits)
     * @since 1.1
     */
    void link(String traceId, String spanId);

    /** Sets flags of the current trace. */
    void newFlags(int flags);

    /**
     * Starts a trace; the call form for processors of your own. Unlike {@link #begin(String, long)}, which takes
     * milliseconds, {@code minimumTraceTime} is in nanoseconds.
     */
    void traceBegin(String name, long minimumTraceTime);

    /**
     * Like {@link #traceBegin}, but only when the current method has no Span yet (another Module may have begun one),
     * and silently otherwise. Call it at method entry, in a traced method.
     *
     * @param minimumTraceTime minimum time of the Span in nanoseconds; a negative value leaves the limit as it is
     *                         configured, or inherited from the enclosing Span
     * @return true when this call began a Span
     * @since 1.2
     */
    boolean traceBeginIfNone(String name, long minimumTraceTime);

    /**
     * Marks the exception that leaves the current method as expected: the Span begun on this method is not in error
     * because of it, in the agent and in zico, and still shows it. {@link #ERROR_MARK} set in another way still
     * counts. An enclosing Span that the exception escapes from is judged on its own. Call it on the error path of a
     * traced method; it does nothing when that method has no Span of its own, and with the streaming tracer.
     *
     * @since 1.2
     */
    void traceErrorExpected();

    /**
     * Handles one request or response header: attaches it as trace attribute (for the first value) and, when
     * it carries trace context ({@link #CTX_HEADERS}, {@link #DH_UBER_CTX}), copies it to the record.
     *
     * @param rec    record to fill
     * @param name   header name
     * @param index  index of the value
     * @param value  header value
     * @param prefix trace attribute name prefix
     */
    void procHeader(Map<String, Object> rec, String name, int index, String value, String prefix);

    /**
     * Begins an Async Span for a processor of your own; same rules as {@link #asyncBegin}. The method shown is the
     * innermost Method Call of the calling thread, or {@code <key class>.async} when there is none.
     *
     * @since 1.1
     */
    void asyncSpanBegin(String traceType, Object key);

    /**
     * Direct-call form of {@link #asyncBeginIn}; the method shown is chosen as in {@link #asyncSpanBegin}.
     *
     * @since 1.1
     */
    void asyncSpanBeginIn(String traceType, Object key, Object contextKey);

    /**
     * Sets an attribute of the open Async Span of {@code key}; same rules as {@link #asyncAttr}.
     *
     * @since 1.1
     */
    void asyncSpanAttr(Object key, String attrName, Object value);

    /**
     * Ends the open Async Span of {@code key}; same rules as {@link #asyncEnd}, with {@code error} the value itself.
     *
     * @return the duration of the Span this call ended (nanoseconds), or -1 when it ended none (the direct form of
     * {@link #ASYNC_DURATION})
     * @since 1.1
     */
    long asyncSpanEnd(Object key, Object error);

    /**
     * Direct-call form of {@link #asyncDetach}: acts on the Span begun on the frame of the innermost Method Call of
     * the calling thread. Call it only on the return or error path of that method.
     *
     * @since 1.1
     */
    void asyncSpanDetach(Object key);

    /**
     * Direct-call form of {@link #asyncBeginFrom}; the method shown is chosen as in {@link #asyncSpanBegin}.
     *
     * @since 1.1
     */
    void asyncSpanBeginFrom(String traceType, Object key, Object carrier, CarrierAccess access);

    /**
     * Direct-call form of {@link #asyncBeginFrom(String, String, String, CarrierAccess, int)}.
     *
     * @since 1.1
     */
    void asyncSpanBeginFrom(String traceType, Object key, Object carrier, CarrierAccess access, int spanKind);

    /**
     * Direct-call form of {@link #asyncInject}.
     *
     * @since 1.1
     */
    void asyncSpanInject(Object key, int spanKind, Object carrier, CarrierAccess access);

    /**
     * Direct-call form of {@link #asyncGet}.
     *
     * @return the attribute of the key's open Async Span, or null when there is none
     * @since 1.1
     */
    Object asyncSpanGet(Object key, String attrName);

    /**
     * Direct-call form of {@link #asyncRekey}.
     *
     * @since 1.1
     */
    void asyncSpanRekey(Object oldKey, Object newKey);

    /**
     * Gives the open Async Span of {@code key} an age limit of its own, in place of {@code tracer.async.timeout}: a
     * Span that is not ended {@code timeoutMs} after it was begun (or detached) is forgotten. For work that is known
     * to stay open for long, such as a streaming response. It only lengthens: a value not above the limit the Span has
     * changes nothing. Does nothing without an open Async Span or for a null key.
     *
     * @since 1.1
     */
    void asyncSpanTimeout(Object key, long timeoutMs);

    /**
     * At a submit point (for example {@code execute(Runnable)}, with the task fetched into {@code keyField}): binds
     * the object in {@code keyField} to the current Span's context, so that {@link #resume} on another thread makes
     * a child Span. Does nothing without a current Span or for a null key. A key that holds an open Async Span keeps
     * it; a key that holds an earlier hand-off is rebound to the newer context. Nothing is wrapped or replaced.
     *
     * @since 1.1
     */
    SpyProcessor handOff(String keyField);

    /**
     * First processor at entry of the receiving method (for example {@code run()}, with {@code this} fetched into
     * {@code keyField}): when the key is bound by {@link #handOff} (or holds an open Async Span), begins on this
     * method's frame a child Span of Trace Type {@code traceType}, as {@link #begin} does; it ends when the method
     * returns. Does nothing when the thread is already inside a trace, or when the key is not bound. The receiving
     * method must be traced.
     *
     * @since 1.1
     */
    SpyProcessor resume(String keyField, String traceType);

    /**
     * Direct-call form of {@link #handOff} for processors of your own.
     *
     * @since 1.1
     */
    void handOffContext(Object key);

    /**
     * Direct-call form of {@link #resume} for processors of your own; call it only at method entry, as
     * {@code traceBegin}.
     *
     * @since 1.1
     */
    void resumeContext(Object key, String traceType);

    /**
     * Like {@link #resume(String, String)}, with the time the work waited recorded and, on request, a hand-off that
     * serves one resume only.
     *
     * @param waitAttr attribute (not null) of a Span resumed from a hand-off: the whole milliseconds ({@code Long})
     *                 between the latest {@link #handOff} of the key and this resume; not set when the key holds an
     *                 open Async Span
     * @param once     true: the hand-off is removed when it is resumed, so its place in the table is free at once, a
     *                 second resume of the key is a miss, and of two concurrent ones only one begins a Span. An open
     *                 Async Span is never removed. A resume that begins no Span because the thread is already inside
     *                 a trace keeps the hand-off
     * @since 1.1
     */
    SpyProcessor resume(String keyField, String traceType, String waitAttr, boolean once);

    /**
     * Direct-call form of {@link #resume(String, String, String, boolean)}; call it only at method entry, as
     * {@code traceBegin}.
     *
     * @return true when this call began a Span
     * @since 1.1
     */
    boolean resumeContext(Object key, String traceType, String waitAttr, boolean once);
}
