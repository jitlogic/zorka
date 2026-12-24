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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.spy;

import com.jitlogic.zorka.api.AttrCopy;
import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.*;
import com.jitlogic.zorka.common.util.ZorkaAsyncThread;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.dyn.DynImpl;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.spy.ltracer.TraceHandler;
import com.jitlogic.zorka.core.spy.output.DTraceFormatter;
import com.jitlogic.zorka.core.spy.output.DTraceFormatterZJ;
import com.jitlogic.zorka.core.spy.output.DTraceOutput;
import com.jitlogic.zorka.core.spy.plugins.*;
import com.jitlogic.zorka.core.spy.tuner.TracerTuner;
import com.jitlogic.zorka.core.util.OverlayClassLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.jitlogic.zorka.common.cbor.TraceAttributes.*;

public abstract class TracerLib implements com.jitlogic.zorka.api.Tracer {

    private static final Logger log = LoggerFactory.getLogger(TracerLib.class);

    public static final int SUBMIT_TRACE = TraceMarker.SUBMIT_TRACE;
    public static final int ALL_METHODS = TraceMarker.ALL_METHODS;
    public static final int DROP_INTERIM = TraceMarker.DROP_INTERIM;
    public static final int TRACE_CALLS = TraceMarker.TRACE_CALLS;
    public static final int ERROR_MARK = TraceMarker.ERROR_MARK;
    public static final int DROP_TRACE = TraceMarker.DROP_TRACE;
    public static final int SUBMIT_MEHTOD = TraceMarker.SUBMIT_METHOD;

    public final static int TR_FORCE_TRACE = TraceRecord.FORCE_TRACE;

    public static final int TUNING_OFF = 0x00;
    public static final int TUNING_SUM = 0x01;
    public static final int TUNING_DET = 0x02;

    // Attribute processing flags
    public static final int PA_MAP_OF_ANY     = 0x0001;
    public static final int PA_MAP_OF_LISTS_1 = 0x0002;
    public static final int PA_MAP_OF_LISTS_N = 0x0003;
    public static final int PA_MAP            = 0x000f;

    public static final int PA_LIST_OF_ANY    = 0x0010;
    public static final int PA_LIST           = 0x00f0;

    public static final int PA_TO_STRING      = 0x1000;
    public static final int PA_WARN_ON_NULL   = 0x2000;

    public final static String DH_B3_TRACEID = "x-b3-traceid";
    public final static String DH_B3_SPANID = "x-b3-spanid";
    public final static String DH_B3_PARENTID = "x-b3-parentspanid";
    public final static String DH_B3_SAMPLED = "x-b3-sampled";
    public final static String DH_B3_FLAGS = "x-b3-flags";
    public final static String DH_B3 = "b3";

    public final static String DH_UBER_TID = "uber-trace-id";
    public final static String DH_UBER_CTX = "uberctx-";

    public final static String DH_W3_TRACEPARENT = "traceparent";
    public final static String DH_W3_TRACESTATE = "tracestate";
    public final static String DTRACE = "DTRACE";
    /** Record field of the duration of the Async Span that {@code asyncEnd} ended (ns). */
    public final static String ASYNC_DURATION = "ASYNC_DURATION";

    public final static Set<String> CTX_HEADERS = ZorkaUtil.constSet(DH_B3_TRACEID, DH_B3_SPANID, DH_B3_PARENTID,
            DH_B3_FLAGS, DH_B3_SAMPLED, DH_B3, DH_UBER_TID, DH_W3_TRACEPARENT, DH_W3_TRACESTATE);

    public static final int F_SAMPLE      = 0x000001; // SAMPLE flag
    public static final int F_DEBUG       = 0x000100; // DEBUG flag
    public static final int F_DROP        = 0x000200; // DROP trace flag
    public static final int F_B3_HDR      = 0x000400; // Use short B3 header form
    public static final int F_SENT        = 0x000800; // Span already sent

    public static final int DFM_MASK   = 0x0f0000; // Context propagation mode
    public static final int DFM_ZIPKIN = 0x010000; // Zipkin context propagation, x-b3-* headers
    public static final int DJM_JAEGER = 0x020000; // Jaeger context propagation
    public static final int DFM_W3C    = 0x030000; // W3C Context Propagation

    /** Span kinds */
    public static final int DFK_MASK       = 0xf00000; // Kind mask
    public static final int DFK_CLIENT     = 0x100000; // Kind: client request
    public static final int DFK_SERVER     = 0x200000; // Kind: server request handling
    public static final int DFK_PRODUCER   = 0x300000; // Kind: message send
    public static final int DFK_CONSUMER   = 0x400000; // Kind: message receive (& handling)
    public static final int DFK_JOB        = 0x500000;
    public static final int DFK_BOOT       = 0x600000;
    public static final int DFK_COMPONENT  = 0x700000;

    public static final Map<Integer,String> SPAN_KINDS = ZorkaUtil.constMap(
        DFK_CLIENT, DSK_CLIENT,
        DFK_SERVER, DSK_SERVER,
        DFK_PRODUCER, DSK_PRODUCER,
        DFK_CONSUMER, DSK_CONSUMER,
        DFK_JOB, DSK_JOB,
        DFK_BOOT, DSK_BOOT,
        DFK_COMPONENT, DSK_COMPONENT
    );

    /** Warned once: Async Spans are not supported by the streaming tracer. */
    private static final AtomicBoolean asyncWarned = new AtomicBoolean();

    /** Propagation mode of {@code tracer.propagation}, read at first use (0: not yet). */
    private volatile int propagationMode;

    /** Symbol ids of the link attributes, resolved once. */
    private final int linksAttr, linksDroppedAttr;

    /** Id of {@code span.kind}, which the distributed tracing processors set on every call. */
    public final int spanKindAttr;

    protected Tracer tracer;
    protected ZorkaConfig config;
    protected SymbolRegistry symbolRegistry;
    protected MetricsRegistry metricsRegistry;
    protected int defaultTraceFlags = TraceMarker.DROP_INTERIM | TraceMarker.THREAD_NAME_ATTR;

    public static final List<String> OPENTRACING_TAGS = Arrays.asList(
        "local.service",
        "server.address",
        "server.port",
        "network.peer.address",
        "network.peer.port",
        "url.full",
        "url.path",
        "http.request.method",
        "http.response.status_code",
        "db.system.name",
        "db.namespace",
        "db.operation.name",
        "db.query.text",
        "messaging.system",
        "messaging.destination.name",
        "rpc.system",
        "rpc.service",
        "rpc.method"
    );

    public TracerLib(SymbolRegistry symbolRegistry, MetricsRegistry metricsRegistry, Tracer tracer, ZorkaConfig config) {
        this.symbolRegistry = symbolRegistry;
        this.linksAttr = symbolRegistry.symbolId("zorka.links");
        this.linksDroppedAttr = symbolRegistry.symbolId("zorka.links.dropped");
        this.spanKindAttr = symbolRegistry.symbolId("span.kind");
        this.metricsRegistry = metricsRegistry;
        this.tracer = tracer;
        this.config = config;

    }

    public void clearOutputs() {
        tracer.shutdown();
    }

    /**
     * Adds matching method to tracer.
     *
     * @param matchers spy matcher objects (created using spy.byXxxx() functions)
     */
    public void include(String... matchers) {
        for (String matcher : matchers) {
            if (matcher != null) {
                log.info("Tracer include: " + matcher);
                tracer.include(SpyMatcher.fromString(matcher));
            }
        }
    }

    public void include(SpyMatcher... matchers) {
        for (SpyMatcher matcher : matchers) {
            if (matcher != null) {
                log.info("Tracer include: " + matcher);
                tracer.include(matcher);
            }
        }
    }

    /**
     * Exclude classes/methods from tracer.
     *
     * @param matchers spy matcher objects (created using spy.byXxxx() functions)
     */
    public void exclude(String... matchers) {
        for (String matcher : matchers) {
            if (matcher != null) {
                log.info("Tracer exclude: " + matcher);
                tracer.include(SpyMatcher.fromString(matcher).exclude());
            }
        }
    }

    public void exclude(SpyMatcher... matchers) {
        for (SpyMatcher matcher : matchers) {
            if (matcher != null) {
                log.info("Tracer exclude: " + matcher);
                tracer.include((matcher).exclude());
            }
        }
    }

    public String listIncludes() {
        StringBuilder sb = new StringBuilder();
        for (SpyMatcher sm : tracer.getMatcherSet().getMatchers()) {
            sb.append(sm.hasFlags(SpyMatcher.EXCLUDE_MATCH) ? "excl: " : "incl: ");
            sb.append(sm);
            sb.append("\n");
        }
        return sb.toString();
    }

    /**
     * Starts a new (named) trace.
     *
     * @param name trace name
     * @return spy processor object marking new trace
     */
    public SpyProcessor begin(String name) {
        return begin(name, -1);
    }

    /**
     * Starts new trace.
     *
     * @param name             trace name
     * @param minimumTraceTime minimum trace time
     * @return spy processor object marking new trace
     */
    public SpyProcessor begin(String name, long minimumTraceTime) {
        return begin(name, minimumTraceTime, defaultTraceFlags);
    }

    /**
     * Starts new trace.
     *
     * @param name             trace name
     * @param minimumTraceTime minimum trace time
     * @param flags            initial flags
     * @return spy processor object marking new trace
     */
    public SpyProcessor begin(String name, long minimumTraceTime, int flags) {
        return new TraceBeginProcessor(tracer, name, minimumTraceTime * 1000000L, flags, symbolRegistry);
    }

    public void traceBegin(String name) {
        traceBegin(name, 0);
    }

    public void traceBegin(String name, long minimumTraceTime) {
        traceBegin(name, minimumTraceTime, defaultTraceFlags);
    }

    public void traceBegin(String name, long minimumTraceTime, int flags) {
        TraceHandler traceBuilder = tracer.getHandler();
        traceBuilder.traceBegin(symbolRegistry.symbolId(name), System.currentTimeMillis(), flags);
        traceBuilder.setMinimumTraceTime(minimumTraceTime);
    }

    @Override
    public boolean traceBeginIfNone(String name, long minimumTraceTime) {
        TraceHandler traceBuilder = tracer.getHandler();
        if (!traceBuilder.traceBeginIfNone(symbolRegistry.symbolId(name), System.currentTimeMillis(), defaultTraceFlags)) {
            return false;
        }
        if (minimumTraceTime >= 0) {
            traceBuilder.setMinimumTraceTime(minimumTraceTime);
        }
        return true;
    }

    @Override
    public void traceErrorExpected() {
        tracer.getHandler().markErrorExpected();
    }

    public SpyProcessor inTrace(String traceName) {
        return new TraceCheckerProcessor(tracer, symbolRegistry.symbolId(traceName));
    }

    @Override
    public SpyProcessor ifInTrace() {
        return new TraceCheckerProcessor(tracer);
    }

    @Override
    public boolean inTrace() {
        return tracer.getHandler().isInAnyTrace();
    }

    public boolean isInTrace(String traceName) {
        return tracer.getHandler().isInTrace(symbolRegistry.symbolId(traceName));
    }

    /**
     * Creates spy processor that attaches attribute to top record of named trace
     * @param traceName trace name to look up
     * @param attrName attribute name
     * @param srcField source field
     * @return spy processor
     */
    public SpyProcessor traceAttr(String traceName, String attrName, String srcField) {
        return new TraceAttrProcessor(symbolRegistry, tracer, TraceAttrProcessor.FIELD_GETTING_PROCESSOR,
                traceName, ZorkaUtil.<String, String>constMap(attrName, srcField));
    }


    /**
     * Creates spy processor that formats a string and attaches it as attribute to trace record.
     *
     * @param attrName  destination attribute name (in trace data)
     * @param srcFormat source field name (from spy record)
     * @return spy processor object adding new trace attribute
     */
    public SpyProcessor formatAttr(String attrName, String srcFormat) {
        return formatTraceAttr(null, attrName, srcFormat);
    }

    public SpyProcessor formatAttrs(Map<String,String> cattrs, String...eattrs) {
        return formatTraceAttrs(null, cattrs, eattrs);
    }

    public SpyProcessor formatTraceAttrs(String traceName, Map<String,String> cattrs, String...eattrs) {
        Map<String,String> attrs = cattrs != null ? new TreeMap<String,String>(cattrs) : new TreeMap<String,String>();
        for (int i = 1; i < eattrs.length; i+=2) {
            attrs.put(eattrs[i-1], eattrs[i]);
        }
        return new TraceAttrProcessor(symbolRegistry, tracer, TraceAttrProcessor.STRING_FORMAT_PROCESSOR,
            traceName, attrs);
    }

    public SpyProcessor formatTraceAttr(String traceName, String attrName, String srcFormat) {
        return new TraceAttrProcessor(symbolRegistry, tracer, TraceAttrProcessor.STRING_FORMAT_PROCESSOR,
                traceName, ZorkaUtil.<String, String>constMap(attrName, srcFormat));
    }

    /**
     * Creates spy processor that attaches tagged attribute to trace record.
     *
     * @param attrName destination attribute name (in trace data)
     * @param srcField source field name (from spy record)
     * @return spy processor object adding new trace attribute
     */
    public SpyProcessor attr(String attrName, String srcField) {
        return new TraceAttrProcessor(symbolRegistry, tracer, TraceAttrProcessor.FIELD_GETTING_PROCESSOR,
                null, ZorkaUtil.<String, String>constMap(attrName, srcField));
    }


    /**
     * Helper function for processing incoming (outgoing) headers as trace attributes.
     * @param rec context record
     * @param name header name
     * @param index index (if many headers with the same name)
     * @param value header value
     * @param prefix prefix to add
     */
    public void procHeader(Map<String,Object> rec, String name, int index, String value, String prefix) {
        if (name == null) return;

        if (index == 0) {
            newAttr(prefix + name + "." + index, value);
        }

        name = name.toLowerCase(Locale.ROOT);

        if (rec != null && (CTX_HEADERS.contains(name) || name.startsWith(DH_UBER_CTX))) {
            rec.put(name, value);
        }
    }


    /**
     * Adds trace attribute to trace record immediately. This is useful for programmatic attribute setting.
     *
     * @param attrName attribute name
     * @param value    attribute value
     */
    public void newAttr(String attrName, Object value) {
        newAttrById(symbolRegistry.symbolId(attrName), value);
    }

    /**
     * Id of an attribute name, for a processor whose names are fixed when it is built: it asks once and uses the
     * {@code ...ById} methods on every call.
     *
     * @return the id, 0 for a null name
     */
    public int attrId(String attrName) {
        return symbolRegistry.symbolId(attrName);
    }

    /** {@link #newAttr} with the attribute given by its {@link #attrId}. */
    public void newAttrById(int attrId, Object value) {
        tracer.getHandler().newAttr(-1, attrId, value);
    }

    /**
     * @param traceName
     * @param attrName
     * @param value
     */
    public void newTraceAttr(String traceName, String attrName, Object value) {
        tracer.getHandler().newAttr(symbolRegistry.symbolId(traceName), symbolRegistry.symbolId(attrName), value);
    }

    @Override
    public SpyProcessor copyAttrs(AttrCopy spec) {
        return new AttrCopyProcessor(spec, DynImpl.instance(), this::newAttr);
    }

    public SpyProcessor procAttr(int flags, String prefix, String src, String...path) {
        return new ProcAttrProcessor(this, flags, prefix, src, path);
    }

    public SpyProcessor markError() {
        return flags(SUBMIT_TRACE|ERROR_MARK);
    }

    /**
     * Creates spy processor that sets flags in trace marker.
     *
     * @param flags flags to set
     * @return spy processor object
     */
    public SpyProcessor flags(int flags) {
        return new TraceFlagsProcessor(tracer, null, 0, flags);
    }

    public SpyProcessor traceFlags(String traceName, int flags) {
        return new TraceFlagsProcessor(tracer, null, symbolRegistry.symbolId(traceName), flags);
    }

    public SpyProcessor recordFlags(int flags) {
        return new TraceRecordFlagsProcessor(tracer, flags);
    }

    public void newFlags(int flags) {
        tracer.getHandler().markTraceFlags(0, flags);
    }

    /**
     * Creates spy processor that sets flags in trace marker only if given record field is null.
     *
     * @param srcField spy record field to be checked
     * @param flags    flags to set
     * @return spy processor object
     */
    public SpyProcessor flags(String srcField, int flags) {
        return new TraceFlagsProcessor(tracer, srcField, 0, flags);
    }


    public SpyProcessor traceFlags(String srcField, String traceName, int flags) {
        return new TraceFlagsProcessor(tracer, srcField, symbolRegistry.symbolId(traceName), flags);
    }

    public SpyProcessor dtraceInput(int defFlags, int addFlags) {
        return new DTraceInputProcessor(tracer, this, defFlags, addFlags);
    }

    /** @deprecated use {@link #injectContext} */
    @Deprecated
    public SpyProcessor dtraceOutput(int delFlags, int addFlags) {
        return new DTraceOutputProcessor(tracer, this, delFlags, addFlags);
    }

    @Override
    public SpyProcessor injectContext(int spanKind, String carrierField, CarrierAccess access) {
        return new InjectContextProcessor(tracer, this, spanKind, carrierField, access);
    }

    @Override
    public SpyProcessor linkFrom(String carrierField, CarrierAccess access) {
        return new LinkProcessor(this, carrierField, access);
    }

    @Override
    public void link(String traceId, String spanId) {
        if (traceId != null && !traceId.isEmpty() && spanId != null && !spanId.isEmpty()) {
            addLink(traceId.toLowerCase(Locale.ROOT) + "-" + spanId.toLowerCase(Locale.ROOT));
        }
    }

    /** Adds {@code <traceId>-<spanId>} to the current Span's links (no-op on the streaming tracer). */
    public void addLink(String link) {
        tracer.getHandler().addLink(linksAttr, linksDroppedAttr, link);
    }

    public DTraceFormatter zipkinJsonFormatter(List<String> tagIncludes) {
        return new DTraceFormatterZJ(config, symbolRegistry, tagIncludes);
    }

    public ZorkaSubmitter<SymbolicRecord> toDtraceOutput(DTraceFormatter formatter, ZorkaSubmitter<PerfTextChunk> sender) {
        return new DTraceOutput(formatter, sender);
    }


    /**
     * Creates trace network sender using HTTP protocol and CBOR representation.
     *
     * @param config Config map
     * @return Submitter object (can be registered later on via tracer.output())
     */
    public abstract ZorkaAsyncThread<SymbolicRecord> toCbor(Map<String, String> config);

    public SpyProcessor filterBy(String srcField, Boolean defval, Set<?> yes, Set<?> no, Set<?> maybe) {
        return new TraceFilterProcessor(tracer, srcField, defval, yes, no, maybe);
    }

    public void filterTrace(boolean decision) {
        tracer.getHandler().markTraceFlags(0, decision ? TraceMarker.SUBMIT_TRACE : TraceMarker.DROP_TRACE);
    }

    public long getTracerMinMethodTime() {
        return TraceHandler.getMinMethodTime();
    }

    /**
     * Sets minimum traced method execution time. Methods that took less time
     * will be discarded from traces and will only reflect in summary call/error counters.
     *
     * @param methodTime minimum execution time (in nanoseconds, 250 microseconds by default)
     */
    public void setTracerMinMethodTime(int methodTime) {
        TraceHandler.setMinMethodTime(methodTime);
    }

    /**
     * Sets minimum traced method execution time. Methods that took less time
     * will be discarded from traces and will only reflect in summary call/error counters.
     *
     * @param methodTime minimum execution time (in nanoseconds, 250 microseconds by default)
     */
    public void setTracerMinMethodTime(long methodTime) {
        TraceHandler.setMinMethodTime(methodTime);
    }

    public long getTracerMinTraceTime() {
        return TraceMarker.getMinTraceTime() / 1000000L;
    }

    /**
     * Sets minimum trace execution time. Traces that laster for shorted period
     * of time will be discarded. Not that this is default setting that can be
     * overridden with spy.begin() method.
     *
     * @param traceTime minimum trace execution time (50 milliseconds by default)
     */
    public void setTracerMinTraceTime(int traceTime) {
        TraceMarker.setMinTraceTime(traceTime * 1000000L);
    }

    /**
     * Sets minimum trace execution time. Traces that laster for shorted period
     * of time will be discarded. Not that this is default setting that can be
     * overridden with spy.begin() method.
     *
     * @param traceTime minimum trace execution time (50 milliseconds by default)
     */
    public void setTracerMinTraceTime(long traceTime) {
        TraceMarker.setMinTraceTime(traceTime * 1000000L);
    }

    /**
     * Sets maximum number of records that will be stored in a single trace.
     * This setting prevents agent from overrunning memory when instrumented
     * code has very long (and complex) execution path. After maximum number
     * is reached, all remaining records will be discarded but numbers of calls
     * and errors of discarded methods will be reflected in summary data.
     *
     * @param maxRecords maximum numbner of trace records
     */
    public void setTracerMaxTraceRecords(int maxRecords) {
        TraceHandler.setMaxTraceRecords(maxRecords);
    }

    public void setTracerMaxTraceRecords(long maxRecords) {
        TraceHandler.setMaxTraceRecords((int) maxRecords);
    }

    public int getTracerMaxTraceRecords() {
        return TraceHandler.getMaxTraceRecords();
    }

    /**
     * Sets whose exception messages are not recorded ({@code tracer.exception.message.exclude}).
     *
     * @param prefixes class name prefixes; none switches it off
     */
    public void setTracerExceptionMessageExclude(List<String> prefixes) {
        TraceHandler.setExceptionMessageRule(new ExceptionMessageRule(prefixes));
    }

    public void setTracerMinTraceCalls(int minCalls) {
        TraceHandler.setMinTraceCalls(minCalls);
    }

    public void setTracerMinTraceCalls(long minCalls) {
        TraceHandler.setMinTraceCalls((int)minCalls);
    }

    public int getTracerMinTraceCalls() {
        return TraceHandler.getMinTraceCalls();
    }

    public void setTraceSpyMethods(boolean tsm) {
        tracer.setTraceSpyMethods(tsm);
    }

    public boolean isTraceSpyMethods() {
        return tracer.isTraceSpyMethods();
    }

    /**
     * Sets default trace marker flags. This setting will be used when beginning new traces
     * without supplying initial flags.
     *
     * @param flags trace flags
     */
    public void setDefaultTraceFlags(int flags) {
        this.defaultTraceFlags = flags;
    }

    public ClassLoader overlayClassLoader(ClassLoader parent, String pattern, ClassLoader overlay) {
        return new OverlayClassLoader(parent, pattern, overlay);
    }

    @Override
    public SpyProcessor asyncBegin(String traceType, String keyField) {
        return new AsyncBeginProcessor(this, traceType, keyField);
    }

    @Override
    public SpyProcessor asyncBeginIn(String traceType, String keyField, String contextKeyField) {
        return new AsyncBeginInProcessor(this, traceType, keyField, contextKeyField);
    }

    @Override
    public SpyProcessor asyncAttr(String keyField, String attrName, String srcField) {
        return new AsyncAttrProcessor(this, keyField, attrName, srcField);
    }

    @Override
    public SpyProcessor asyncEnd(String keyField, String errorField) {
        return new AsyncEndProcessor(this, keyField, errorField);
    }

    @Override
    public void asyncSpanBegin(String traceType, Object key) {
        asyncSpanBegin(traceType, key, null);
    }

    /**
     * Begins an Async Span for a Probe: the method shown is the one of the Probe's context.
     *
     * @param ctx context of the Probe ({@code .CTX} of the record), null for the rule of the direct form
     */
    public void asyncSpanBegin(String traceType, Object key, SpyContext ctx) {
        LTracer lt = asyncTarget();
        if (lt != null && key != null) {
            lt.asyncBegin(traceType, key, asyncMid(lt, ctx, key));
        }
    }

    @Override
    public void asyncSpanBeginIn(String traceType, Object key, Object contextKey) {
        asyncSpanBeginIn(traceType, key, contextKey, null);
    }

    /**
     * Begins an Async Span in the context bound to {@code contextKey} for a Probe: the method shown is the one of the
     * Probe's context.
     *
     * @param ctx context of the Probe ({@code .CTX} of the record), null for the rule of the direct form
     */
    public void asyncSpanBeginIn(String traceType, Object key, Object contextKey, SpyContext ctx) {
        LTracer lt = asyncTarget();
        if (lt != null && key != null) {
            lt.asyncBeginIn(traceType, key, asyncMid(lt, ctx, key), contextKey);
        }
    }

    @Override
    public void asyncSpanAttr(Object key, String attrName, Object value) {
        LTracer lt = asyncTarget();
        if (lt != null && key != null && value != null) {
            lt.asyncAttr(key, symbolRegistry.symbolId(attrName), value);
        }
    }

    /** {@link #asyncSpanAttr} with the attribute given by its {@link #attrId}. */
    public void asyncSpanAttrById(Object key, int attrId, Object value) {
        LTracer lt = asyncTarget();
        if (lt != null && key != null && value != null) {
            lt.asyncAttr(key, attrId, value);
        }
    }

    @Override
    public long asyncSpanEnd(Object key, Object error) {
        LTracer lt = asyncTarget();
        return lt != null && key != null ? lt.asyncEnd(key, error) : -1;
    }

    @Override
    public SpyProcessor asyncGet(String keyField, String attrName, String dstField) {
        return new AsyncGetProcessor(this, keyField, attrName, dstField);
    }

    @Override
    public Object asyncSpanGet(Object key, String attrName) {
        LTracer lt = asyncTarget();
        return lt != null && key != null && attrName != null
                ? lt.asyncGet(key, symbolRegistry.symbolId(attrName)) : null;
    }

    /** {@link #asyncSpanGet} with the attribute given by its {@link #attrId}; nothing for 0 (no name). */
    public Object asyncSpanGetById(Object key, int attrId) {
        LTracer lt = asyncTarget();
        return lt != null && key != null && attrId != 0 ? lt.asyncGet(key, attrId) : null;
    }

    @Override
    public SpyProcessor asyncDetach(String keyField) {
        return new AsyncDetachProcessor(this, keyField);
    }

    @Override
    public void asyncSpanDetach(Object key) {
        asyncSpanDetach(key, null);
    }

    /**
     * Detaches the Span of the Probe's method frame.
     *
     * @param ctx context of the Probe ({@code .CTX} of the record): the innermost frame must be its method; null
     *            for the direct form (any innermost frame)
     */
    public void asyncSpanDetach(Object key, SpyContext ctx) {
        LTracer lt = asyncTarget();
        if (lt != null && key != null) {
            lt.detach(key, ctx != null
                    ? symbolRegistry.methodId(ctx.getClassName(), ctx.getMethodName(), ctx.getMethodSignature()) : 0);
        }
    }

    @Override
    public SpyProcessor asyncBeginFrom(String traceType, String keyField, String carrierField, CarrierAccess access) {
        return new AsyncBeginFromProcessor(this, traceType, keyField, carrierField, access, DFK_SERVER);
    }

    @Override
    public SpyProcessor asyncBeginFrom(String traceType, String keyField, String carrierField, CarrierAccess access,
                                       int spanKind) {
        return new AsyncBeginFromProcessor(this, traceType, keyField, carrierField, access, spanKind);
    }

    @Override
    public void asyncSpanBeginFrom(String traceType, Object key, Object carrier, CarrierAccess access, int spanKind) {
        asyncSpanBeginFrom(traceType, key, carrier, access, null, spanKind);
    }

    @Override
    public void asyncSpanBeginFrom(String traceType, Object key, Object carrier, CarrierAccess access) {
        asyncSpanBeginFrom(traceType, key, carrier, access, null);
    }

    /**
     * Begins an inbound Async Span for a Probe: the method shown is the one of the Probe's context.
     *
     * @param ctx context of the Probe ({@code .CTX} of the record), null for the rule of the direct form
     */
    public void asyncSpanBeginFrom(String traceType, Object key, Object carrier, CarrierAccess access,
                                   SpyContext ctx) {
        asyncSpanBeginFrom(traceType, key, carrier, access, ctx, DFK_SERVER);
    }

    /**
     * Begins an inbound Async Span of the given {@code DFK_*} kind for a Probe.
     *
     * @param ctx context of the Probe ({@code .CTX} of the record), null for the rule of the direct form
     */
    public void asyncSpanBeginFrom(String traceType, Object key, Object carrier, CarrierAccess access,
                                   SpyContext ctx, int spanKind) {
        LTracer lt = asyncTarget();
        if (lt != null && key != null) {
            lt.asyncBeginFrom(traceType, key, asyncMid(lt, ctx, key), carrier, access, spanKind);
        }
    }

    @Override
    public SpyProcessor asyncInject(String keyField, int spanKind, String carrierField, CarrierAccess access) {
        return new AsyncInjectProcessor(this, keyField, spanKind, carrierField, access);
    }

    @Override
    public void asyncSpanInject(Object key, int spanKind, Object carrier, CarrierAccess access) {
        LTracer lt = asyncTarget();
        if (lt != null && key != null) {
            lt.asyncInject(key, spanKind, carrier, access, propagationMode());
        }
    }

    /** @return the propagation mode ({@code DFM_*}) of {@code tracer.propagation} */
    public int propagationMode() {
        int m = propagationMode;
        if (m == 0) {
            m = propagation(config != null ? config.stringCfg("tracer.propagation", "zipkin") : "zipkin");
            propagationMode = m;
        }
        return m;
    }

    /**
     * @param name value of {@code tracer.propagation}
     * @return its propagation mode: {@link #DJM_JAEGER} for jaeger, {@link #DFM_W3C} for w3c, {@link #DFM_ZIPKIN}
     * for zipkin and any other value
     */
    public static int propagation(String name) {
        switch (name.trim().toLowerCase(Locale.ROOT)) {
            case "jaeger":
                return DJM_JAEGER;
            case "w3c":
                return DFM_W3C;
            default:
                return DFM_ZIPKIN;
        }
    }

    @Override
    public SpyProcessor asyncRekey(String oldKeyField, String newKeyField) {
        return new AsyncRekeyProcessor(this, oldKeyField, newKeyField);
    }

    @Override
    public void asyncSpanRekey(Object oldKey, Object newKey) {
        LTracer lt = asyncTarget();
        if (lt != null && oldKey != null && newKey != null) {
            lt.rekey(oldKey, newKey);
        }
    }

    @Override
    public void asyncSpanTimeout(Object key, long timeoutMs) {
        LTracer lt = asyncTarget();
        if (lt != null && key != null) {
            lt.asyncTimeout(key, TimeUnit.MILLISECONDS.toNanos(timeoutMs));
        }
    }

    @Override
    public SpyProcessor handOff(String keyField) {
        return new HandOffProcessor(this, keyField);
    }

    @Override
    public SpyProcessor resume(String keyField, String traceType) {
        return new ResumeProcessor(this, keyField, traceType);
    }

    @Override
    public void handOffContext(Object key) {
        LTracer lt = asyncTarget();
        if (lt != null && key != null) {
            lt.handOff(key);
        }
    }

    @Override
    public void resumeContext(Object key, String traceType) {
        LTracer lt = asyncTarget();
        if (lt != null && key != null) {
            lt.resume(key, traceType);
        }
    }

    @Override
    public SpyProcessor resume(String keyField, String traceType, String waitAttr, boolean once) {
        return new ResumeProcessor(this, keyField, traceType, waitAttr, once);
    }

    @Override
    public boolean resumeContext(Object key, String traceType, String waitAttr, boolean once) {
        LTracer lt = asyncTarget();
        return lt != null && key != null && lt.resume(key, traceType, waitAttr, once);
    }

    /** @return the local tracer when Async Spans are on; null when they do nothing (tracer off, streaming tracer) */
    private LTracer asyncTarget() {
        if (tracer instanceof LTracer) {
            LTracer lt = (LTracer) tracer;
            return lt.isAsyncEnabled() ? lt : null;
        }
        if (asyncWarned.compareAndSet(false, true)) {
            log.warn("Async Spans and context hand-off need the local tracer (tracer.type = local); with the streaming tracer they do nothing.");
        }
        return null;
    }

    private int asyncMid(LTracer lt, SpyContext ctx, Object key) {
        if (ctx != null) {
            int mid = ctx.methodId;
            if (mid == 0) {
                mid = symbolRegistry.methodId(ctx.getClassName(), ctx.getMethodName(), ctx.getMethodSignature());
                ctx.methodId = mid;
            }
            return mid;
        }
        int mid = lt.getLtHandler().currentMid();
        return mid != 0 ? mid : symbolRegistry.methodId(key.getClass().getName(), "async", "()V");
    }

    /**
     * Configures tracer output.
     *
     * @param output trace processing object
     */
    public void output(ZorkaSubmitter<SymbolicRecord> output) {
        log.info("Adding output: " + output);
        tracer.addOutput(output);
    }

    public String tunerStatus() {
        TracerTuner tt = tracer.getTracerTuner();
        if (tt == null) return "N/A";

        return tt.getStatus();
    }

    public String tunerExclude(int nitems) {
        TracerTuner tt = tracer.getTracerTuner();
        if (tt == null) return "Tuner is disabled.";

        return "Excluded: " +  tt.exclude(nitems, true) + " (items left: " + tt.getRankList().size() + ")";
    }

    public void setTuningEnabled(boolean tuningEnabled) {
        TraceHandler.setTuningEnabled(tuningEnabled);
    }
}
