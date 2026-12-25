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
package com.jitlogic.zorka.instrument.db.r2dbc;

import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.AgentAttrs;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.db.DbMetrics;
import com.jitlogic.zorka.instrument.db.DbOperations;
import com.jitlogic.zorka.instrument.db.WeakIdentityMap;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * The driver-independent part of the R2DBC Spans: how a statement reaches the object that stands for its request in
 * the driver (the key of its Span), and the chains that begin and end the Span and count it.
 *
 * <p>A statement is linked in steps, because {@code execute()} only assembles a publisher and the request is made when
 * that is subscribed to, or even later. Each step runs inside a method of the driver: it finds what the enclosing one
 * left in the {@link Frame} of the thread, and leaves the next object it made in a weak map.</p>
 * <ol>
 *   <li>{@link StatementInfo}: what {@code createStatement}, {@code createBatch} and {@code add} tell, by statement
 *       object;</li>
 *   <li>{@link Execution}: one {@code execute()}, with its parent and its Spring attributes; {@code Frame.execution}
 *       while the driver assembles the publisher of this execution;</li>
 *   <li>{@link Link}: one subscription of it; {@code Frame.link} while the driver subscribes.</li>
 * </ol>
 *
 * <p>Nothing of the application or the driver is wrapped, replaced or subscribed to, and the maps hold their keys
 * weakly. A value must not lead to its key: driver objects are held by weak reference only.</p>
 *
 * <p>What a request alone needs is forgotten when it ends. What a further subscription of the same {@code execute()}
 * needs stays until the garbage collector takes its key, so the maps also have to hold finished statements: three
 * entries of {@link #executions} for one without parameters on PostgreSQL, else one.</p>
 */
final class R2dbcSpans {

    static final String TEXT = "db.query.text";
    static final String BATCH_SIZE = "db.operation.batch.size";
    static final String PORT = "server.port";
    static final String STATUS = "db.response.status_code";
    static final String ERROR_TYPE = "error.type";
    static final String OUTCOME = "zorka.db.async.outcome";
    static final String API = "spring.r2dbc.api";
    static final String ENTITY = "spring.data.entity.name";

    static final String COMPLETE = "complete";
    static final String CANCEL = "cancel";
    static final String ERROR = "error";

    /** Record field of the key of the Span. */
    static final String KEY = "R2DBC_KEY";
    /** Record field of the object whose hand-off is the parent of the Span. */
    static final String PARENT = "R2DBC_PARENT";
    /** Record field of the error of a Span: a {@code Throwable}, or anything else for one that is no exception. */
    static final String ERR = "R2DBC_ERR";
    /** Record field of what a frame held before the Probe's method; present only when the Probe changed the frame. */
    private static final String SAVED = "R2DBC_SAVED";

    /**
     * Most entries of each map. Whatever does not fit counts in {@code AsyncOverflow}. A refused statement or client
     * costs the Span, and so does any one refused object of an execution: with only some of them known, its error or
     * cancel could be missed, so no Span begins. When that happens to a later binding while the Span is open, the Span
     * still ends with an error of the server, else it may expire or miss a cancel. A refused {@code ResultFunction}
     * costs only the entity of its Span, whose {@link #API} is then {@code database_client}; a refused SQL Server
     * address only the address; a refused connection nothing, its attributes are read again for each statement.
     */
    static final int MAX = 100000;

    /** The latest executions kept per client: those assembled together and subscribed to one after the other. */
    private static final int RECENT = 16;

    /** A parameter marker, named or not: a driver may send {@code ?} where the statement has {@code :id}. */
    private static final Pattern MARKER = Pattern.compile("[?:]\\w+");

    /** A statement or batch of a driver. Used by one thread at a time, as statements are. */
    static final class StatementInfo {

        private final R2dbcDriver driver;
        private final Map<String, Object> connection;
        /** The statements of a batch, or the one SQL. */
        private final List<String> sql = new ArrayList<String>(1);
        private final boolean batch;
        private int bindings = 1;

        StatementInfo(R2dbcDriver driver, Map<String, Object> connection, String sql) {
            this.driver = driver;
            this.connection = connection;
            this.batch = sql == null;
            if (sql != null) {
                this.sql.add(sql);
            }
        }

        /** {@code Statement.add()} or {@code Batch.add(sql)}. */
        void add(String added) {
            if (!batch) {
                bindings++;
            } else if (added != null) {
                sql.add(added);
            }
        }
    }

    /** One {@code execute()} of a statement. */
    static final class Execution {

        private final StatementInfo statement;
        private final List<String> sql;
        private int bindings;
        /** The object with the caller's context, null for none. */
        private final WeakReference<Object> parent;
        /** Never read: keeps {@link #parent} from the garbage collector until {@link #releaseParent}. */
        private volatile Object pin;
        private final Map<String, Object> spring;
        /** The SQL as the driver sends it, when it differs from the statement's. */
        private volatile String text;
        /** The object the driver makes for this execution, the key of a Span over several requests. */
        private volatile WeakReference<Object> owner;
        /** The latest subscription. */
        private volatile Link last;
        /** An object of it found no place: an error or a cancel could be missed, so no Span begins. */
        private volatile boolean refused;

        /** Requests the driver makes for it, one after the other: one Span over all of them. */
        private volatile int requests = 1;
        /** True when the driver makes the publisher of a request each time a result is consumed. */
        private volatile boolean deferred;

        private Execution(StatementInfo statement, Object parent, Map<String, Object> spring) {
            this.statement = statement;
            this.sql = new ArrayList<String>(statement.sql);
            this.bindings = statement.bindings;
            this.parent = new WeakReference<Object>(parent);
            this.pin = parent;
            this.spring = spring;
        }

        /**
         * From now on the parent stays only as long as the application refers to it, and with it its place in the
         * tracer's table: this execution may stay for one garbage collection more.
         */
        void releaseParent() {
            pin = null;
        }

        boolean isBatch() {
            return statement.batch;
        }

        /** The number of bindings the driver has, where {@code add()} alone does not tell it. */
        void bindings(int n) {
            bindings = n;
        }

        /** The driver makes one request per binding, when the result of that binding is consumed. */
        void requestPerBinding() {
            requests = bindings;
            deferred = true;
        }

        /** @return true when {@code part} is one of the statements, or one of those a statement joins with ';' */
        boolean hasStatement(String part) {
            for (String s : sql) {
                if (s.equals(part)) {
                    return true;
                }
                if (s.length() > part.length() && s.contains(part)) {
                    for (String p : s.split(";")) {
                        if (p.trim().equals(part)) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }

        /** @return true when a request of {@code sent} can be one of this execution */
        boolean sends(String sent) {
            return sends(sent, 0) || sends(unmarked(sent), 1) || sends(sent, 2);
        }

        /**
         * @param sent the SQL of one request, {@link #unmarked} for pass 1; null for a batch that the driver sends
         *             statement by statement
         * @param pass 0 for the SQL of a statement as it is, 1 with rewritten markers, 2 with something appended
         */
        private boolean sends(String sent, int pass) {
            if (sent == null) {
                return statement.batch;
            }
            if (pass == 0) {
                return hasStatement(sent);
            }
            for (String s : sql) {
                if (pass == 1 ? unmarked(s).equals(sent) : sent.startsWith(s)) {
                    return true;
                }
            }
            return false;
        }

        /** @return the execution of one request: of one statement of a batch when that is sent alone */
        private Execution sent(String sent) {
            StatementInfo of = statement.batch && sql.contains(sent)
                ? new StatementInfo(statement.driver, statement.connection, sent) : statement;
            Execution ret = new Execution(of, parent.get(), spring);
            if (of == statement) {
                ret.bindings = bindings;
            }
            if (of != statement || !statement.batch) {
                ret.text = sent; // a batch sent whole is told as its statements
            }
            ret.refused = refused;
            return ret;
        }

        /** The attributes of a Span over the whole execution, each in the record field of its name. */
        private void attributes(Map<String, Object> rec) {
            int size = statement.batch ? sql.size() : bindings;
            rec.put(TEXT, text != null ? text : String.join("; ", sql));
            if (statement.batch || size > 1) {
                rec.put(DbMetrics.OPERATION, DbOperations.batch(commonOperation()));
                rec.put(BATCH_SIZE, size);
            } else {
                rec.put(DbMetrics.OPERATION, commonOperation());
            }
            context(rec);
        }

        /** The attributes that do not depend on the SQL. */
        void context(Map<String, Object> rec) {
            rec.put(PARENT, parent.get());
            rec.put(DbMetrics.SYSTEM, statement.driver.system());
            rec.putAll(statement.connection);
            rec.putAll(spring);
        }

        /** @return the operation all statements have, or null */
        private String commonOperation() {
            String common = null;
            for (String s : sql) {
                String op = DbOperations.of(s);
                if (common != null && !common.equals(op)) {
                    return null;
                }
                common = op;
            }
            return common;
        }
    }

    /** One subscription of an execution: at most one Span. */
    static final class Link {

        private final Execution execution;
        private final AtomicBoolean begun = new AtomicBoolean();
        /** True when the Span is in the tracer's table: it cannot end before. */
        private volatile boolean open;
        private final AtomicBoolean ended = new AtomicBoolean();
        private volatile boolean cancelled;
        /** Requests that have to complete before the Span does. */
        private final AtomicInteger requests;
        private volatile WeakReference<Object> key;
        /** The subscribers and publishers known only for the request that runs. */
        private final Queue<WeakReference<Object>> transients = new ConcurrentLinkedQueue<WeakReference<Object>>();

        private Link(Execution execution) {
            this.execution = execution;
            this.requests = new AtomicInteger(execution.requests);
        }
    }

    /** What the driver and Spring methods running on a thread left for the ones they call. */
    static final class Frame {
        Execution execution;
        Link link;
        /** The {@code ResultFunction} being applied. */
        Object function;
        /** Attributes of the {@code R2dbcEntityTemplate} operation running. */
        Map<String, Object> entity;
        /** The statement whose {@code add} runs. */
        StatementInfo adding;
        /** True while the driver makes statements for itself. */
        Boolean internal;
        /** What one method of a driver leaves for another that follows it on the thread; each takes its own type. */
        Object pending;
        /** What holds while a method of a driver runs; each reads its own type. */
        Object scope;
    }

    /** One slot of a {@link Frame}. */
    interface Slot<T> {
        /** Sets the slot. @return what it held */
        T swap(Frame frame, T value);
    }

    static final Slot<Execution> EXECUTION = (f, v) -> {
        Execution old = f.execution;
        f.execution = v;
        return old;
    };
    static final Slot<Link> LINK = (f, v) -> {
        Link old = f.link;
        f.link = v;
        return old;
    };
    static final Slot<Object> FUNCTION = (f, v) -> {
        Object old = f.function;
        f.function = v;
        return old;
    };
    static final Slot<Map<String, Object>> ENTITY_ATTRS = (f, v) -> {
        Map<String, Object> old = f.entity;
        f.entity = v;
        return old;
    };
    static final Slot<StatementInfo> ADDING = (f, v) -> {
        StatementInfo old = f.adding;
        f.adding = v;
        return old;
    };

    static final Slot<Boolean> INTERNAL = (f, v) -> {
        Boolean old = f.internal;
        f.internal = v;
        return old;
    };
    static final Slot<Object> SCOPE = (f, v) -> {
        Object old = f.scope;
        f.scope = v;
        return old;
    };

    private final Spy spy;
    private final Tracer tracer;
    private final DbMetrics.Operations metric;
    private final Map<String, String> agentAttrs;
    private final boolean dtrace;

    private final Map<String, R2dbcDriver> drivers = new HashMap<String, R2dbcDriver>();
    private final ThreadLocal<Frame> frames = new ThreadLocal<Frame>() {
        @Override
        protected Frame initialValue() {
            return new Frame();
        }
    };

    /** Attributes of each driver connection. */
    private final WeakIdentityMap<Map<String, Object>> connections;
    private final WeakIdentityMap<StatementInfo> statements;
    /** Attributes of the {@code ResultFunction}s made by an {@code R2dbcEntityTemplate} operation. */
    private final WeakIdentityMap<Map<String, Object>> functions;
    /** By objects the driver makes while it assembles or subscribes to an execution. */
    private final WeakIdentityMap<Execution> executions;
    /** By subscriber or request of the driver. */
    private final WeakIdentityMap<Link> links;
    private final int max;
    /** The latest first, by the object of the driver that sends the SQL of a connection. */
    private final WeakIdentityMap<Deque<Execution>> clients;

    /** @param max most entries of each map, {@link #MAX} but in tests */
    R2dbcSpans(ModuleContext ctx, ProbeGroup group, boolean dtrace, int max) {
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.metric = DbMetrics.operations(group.metrics());
        this.agentAttrs = ctx.agentAttrs();
        this.dtrace = dtrace;
        this.max = max;
        this.connections = new WeakIdentityMap<Map<String, Object>>(max);
        this.statements = new WeakIdentityMap<StatementInfo>(max);
        this.functions = new WeakIdentityMap<Map<String, Object>>(max);
        this.executions = new WeakIdentityMap<Execution>(max);
        this.links = new WeakIdentityMap<Link>(max);
        this.clients = new WeakIdentityMap<Deque<Execution>>(max);
    }

    /** @return most entries of a map */
    int limit() {
        return max;
    }

    /** @return a processor that does the step and goes on */
    static SpyProcessor step(Consumer<Map<String, Object>> step) {
        return rec -> {
            step.accept(rec);
            return rec;
        };
    }

    /** @return a processor that stops the chain when the condition does not hold */
    static SpyProcessor when(Predicate<Map<String, Object>> condition) {
        return rec -> condition.test(rec) ? rec : null;
    }

    // Frames

    Frame frame() {
        return frames.get();
    }

    /** Sets a slot of the thread's frame until {@link #leave} of the same method call. */
    <T> void enter(Map<String, Object> rec, Slot<T> slot, T value) {
        rec.put(SAVED, slot.swap(frame(), value));
    }

    /** The processor that gives a slot back, at return and at error, when the entry of the call set it. */
    @SuppressWarnings("unchecked")
    <T> SpyProcessor leave(Slot<T> slot) {
        return rec -> {
            if (rec.containsKey(SAVED)) {
                slot.swap(frame(), (T) rec.remove(SAVED));
            }
            return rec;
        };
    }

    // Statements

    /** Remembers a value under a driver's object. @return false when the map is full, which is counted */
    static <V> boolean keep(WeakIdentityMap<V> map, Object key, V value) {
        if (map.put(key, value)) {
            return true;
        }
        TracerModule.countAsyncOverflow();
        return false;
    }

    void driver(R2dbcDriver driver) {
        drivers.put(driver.connectionClass(), driver);
    }

    /**
     * A statement made by a connection: kept when the connection is one of a known driver, not of a pool or another
     * decorator, and does not make the statement for itself.
     *
     * @param sql its SQL, null for a batch
     */
    void created(Object connection, Object statement, String sql) {
        R2dbcDriver driver = connection != null ? drivers.get(connection.getClass().getName()) : null;
        if (driver == null || frame().internal != null) {
            return;
        }
        Map<String, Object> attrs = connections.get(connection);
        if (attrs == null) {
            attrs = new HashMap<String, Object>();
            driver.connection(connection, attrs);
            keep(connections, connection, attrs);
        }
        keep(statements, statement, new StatementInfo(driver, attrs, sql));
    }

    StatementInfo statement(Object statement) {
        return statements.get(statement);
    }

    /** At entry of {@code execute}: the frame holds the new execution until the method returns. */
    void execute(Map<String, Object> rec, Object statement) {
        StatementInfo info = statements.get(statement);
        Frame frame = frame();
        if (info == null || frame.execution != null && frame.execution.statement == info) {
            return; // a decorator, a statement the driver made for itself, or the method behind a compiler bridge
        }
        Execution execution = new Execution(info, frame.function, springAttributes(frame.function));
        enter(rec, EXECUTION, execution);
        info.driver.executing(statement, execution);
    }

    // Executions found by their SQL

    /** Keeps an execution under the object that will send its SQL, among the latest ones of that object. */
    void keepRecent(Object client, Execution execution) {
        if (client == null) {
            return;
        }
        execution.releaseParent(); // a connection lives long
        Deque<Execution> recent = clients.get(client);
        if (recent == null) {
            recent = new ArrayDeque<Execution>();
            if (!keep(clients, client, recent)) {
                return;
            }
        }
        synchronized (recent) {
            recent.addFirst(execution);
            if (recent.size() > RECENT) {
                recent.removeLast();
            }
        }
    }

    /**
     * @param sql       what the client sends, null for the latest batch of one sent statement by statement
     * @param rewritten true when the driver may send more than a statement's SQL (other markers, a suffix, a batch
     *                  joined into one)
     * @return the latest remembered execution that sends it, as it is sent, or null
     */
    Execution recent(Object client, String sql, boolean rewritten) {
        Deque<Execution> recent = clients.get(client);
        if (recent != null) {
            synchronized (recent) {
                for (int pass = 0; pass <= (rewritten ? 2 : 0); pass++) {
                    String sent = pass == 1 && sql != null ? unmarked(sql) : sql;
                    for (Execution e : recent) {
                        if (e.sends(sent, pass)) {
                            return e.sent(sql);
                        }
                    }
                }
            }
        }
        return null;
    }

    private static String unmarked(String sql) {
        return MARKER.matcher(sql).replaceAll("?");
    }

    // Spring

    /** Attributes of the Spans under a {@code ResultFunction} that is made now. */
    void function(Object function) {
        Map<String, Object> entity = frame().entity;
        if (entity != null) {
            keep(functions, function, entity);
        }
    }

    private Map<String, Object> springAttributes(Object function) {
        if (function == null) {
            return Collections.emptyMap();
        }
        Map<String, Object> attrs = functions.get(function);
        return attrs != null ? attrs : Collections.<String, Object>singletonMap(API, "database_client");
    }

    // Linking of asynchronous drivers

    /** Remembers the thread's current execution under an object the driver made for it. */
    void assembled(Object obj) {
        remember(obj, frame().execution);
    }

    /** As {@link #assembled}, for the object that sends one statement of the batch this thread executes. */
    void assembled(Object obj, String sql) {
        Execution execution = frame().execution;
        if (execution != null) {
            keep(executions, obj, execution.sent(sql));
        }
    }

    /** As {@link #assembled}, for the one object that lives as long as the execution; {@code sql} is what it sends. */
    void owned(Object owner, String sql) {
        Execution execution = frame().execution;
        if (execution != null && owner != null) {
            execution.text = sql;
            execution.owner = new WeakReference<Object>(owner);
            remember(owner, execution);
        }
    }

    /** Remembers an execution under an object the driver made for it. */
    void remember(Object obj, Execution execution) {
        if (!keep(executions, obj, execution)) {
            execution.refused = true;
        }
    }

    /** @return the execution an object was made for, or null */
    Execution execution(Object obj) {
        return executions.get(obj);
    }

    /**
     * At entry of the subscribe method of a publisher the driver made: the frame holds the subscription's link until
     * the method returns, none for a publisher of no known execution.
     *
     * @param subscriber the subscriber given, by which {@link #link} finds the link again
     */
    void subscribe(Map<String, Object> rec, Object publisher, Object subscriber) {
        Execution execution = executions.get(publisher);
        Link outer = frame().link;
        Link link = null;
        if (execution != null) {
            Link last = execution.last;
            if (outer != null && outer.execution == execution && !outer.begun.get()) {
                link = outer; // an operator inside the publisher of the same execution
            } else if (execution.requests > 1 && last != null && !last.ended.get()) {
                link = last; // the request of the next binding
            } else {
                link = new Link(execution);
                execution.last = link;
            }
            if (keep(links, subscriber, link)) {
                link.transients.add(new WeakReference<Object>(subscriber));
            } else {
                execution.refused = true;
            }
            if (execution.deferred) {
                link.transients.add(new WeakReference<Object>(publisher));
            }
        }
        enter(rec, LINK, link);
    }

    /** @return the link of the latest subscription of the execution an object was made for, or null */
    Link lastLink(Object obj) {
        Execution execution = executions.get(obj);
        return execution != null ? execution.last : null;
    }

    /**
     * Binds a request the driver makes to the subscription running on this thread.
     *
     * @return true when the Span begins with it: the record then has its key and attributes, for {@link #begin()},
     *         and {@link #opened} of the request has to follow
     */
    boolean request(Map<String, Object> rec, Object request) {
        Link link = frame().link;
        if (link == null || request == null) {
            return false;
        }
        if (!keep(links, request, link)) {
            link.execution.refused = true; // a Span whose request is not known would never end
        }
        if (link.execution.refused || !link.begun.compareAndSet(false, true)) {
            return false;
        }
        Execution execution = link.execution;
        Object owner = execution.requests > 1 && execution.owner != null ? execution.owner.get() : null;
        beginning(rec, link, owner != null ? owner : request);
        return true;
    }

    /**
     * As {@link #request(Map, Object)}, for a request whose execution is known without a subscription; after
     * {@link #begin()}, {@link #opened} has to follow.
     */
    boolean request(Map<String, Object> rec, Object request, Execution execution) {
        Link link = execution != null && !execution.refused && request != null ? new Link(execution) : null;
        if (link == null || !keep(links, request, link)) {
            return false;
        }
        beginning(rec, link, request);
        return true;
    }

    /** Puts into the record what the Span of a link begins with: its key and attributes. */
    private void beginning(Map<String, Object> rec, Link link, Object key) {
        link.key = new WeakReference<Object>(key);
        rec.put(KEY, key);
        link.execution.attributes(rec);
        link.execution.releaseParent(); // the record holds it while the Span begins
    }

    /** The Span of a request has begun and can end from now on. */
    void opened(Object request) {
        Link link = links.get(request);
        if (link != null) {
            link.open = true;
        }
    }

    /** @return true when the execution of a request can have sent {@code sql} */
    boolean sends(Object request, String sql) {
        Link link = links.get(request);
        return link != null && link.execution.sends(sql);
    }

    /** @return the link of a request whose Span has begun, or null */
    Link link(Object request) {
        return links.get(request);
    }

    /**
     * A request has completed. @return true when the Span ends with it, as {@link #ended}
     */
    boolean completed(Map<String, Object> rec, Object request) {
        Link link = finished(request);
        if (link == null || link.requests.decrementAndGet() > 0 && !link.cancelled) {
            return false;
        }
        return ended(rec, link, link.cancelled ? CANCEL : COMPLETE);
    }

    /**
     * A request has failed.
     *
     * @param error the exception, or the code the server answered with
     * @return true when the Span ends with it, as {@link #ended}
     */
    boolean failed(Map<String, Object> rec, Object request, Object error) {
        if (!ended(rec, finished(request), ERROR)) {
            return false;
        }
        if (error instanceof Throwable) {
            error(rec, (Throwable) error);
        } else {
            error(rec, error);
        }
        return true;
    }

    /**
     * The application has cancelled. @return true when the Span ends with it, as {@link #ended}; one that is just
     * beginning on another thread ends when the driver has drained its request
     */
    boolean cancelled(Map<String, Object> rec, Object subscriber) {
        Link link = links.get(subscriber);
        if (link != null) {
            link.cancelled = true;
        }
        return ended(rec, link, CANCEL);
    }

    /** Forgets a request that is over, with all that was known for it alone. @return its link, or null */
    private Link finished(Object request) {
        Link link = links.remove(request);
        if (link != null) {
            WeakReference<Object> ref;
            while ((ref = link.transients.poll()) != null) {
                Object obj = ref.get();
                links.remove(obj);
                if (link.execution.deferred) {
                    executions.remove(obj);
                }
            }
        }
        return link;
    }

    /**
     * The one end of a link's Span, whichever terminal event of the driver comes first.
     *
     * @return true for that first event: the record then has the key and the outcome, for {@link #end()}
     */
    boolean ended(Map<String, Object> rec, Link link, String outcome) {
        if (link == null || !link.open || !link.ended.compareAndSet(false, true)) {
            return false;
        }
        WeakReference<Object> key = link.key;
        rec.put(KEY, key != null ? key.get() : null);
        rec.put(OUTCOME, outcome);
        return true;
    }

    /** An error the server answered with: its code is the {@code error.type}, and no exception is recorded. */
    static void error(Map<String, Object> rec, Object code) {
        String status = code != null ? code.toString() : null;
        rec.put(ERR, Boolean.TRUE);
        rec.put(STATUS, status);
        rec.put(ERROR_TYPE, status != null ? status : "_OTHER");
        rec.put(Spy.ERROR_TYPE, rec.get(ERROR_TYPE));
    }

    /** An exception that ended the statement. */
    static void error(Map<String, Object> rec, Throwable e) {
        rec.put(ERR, e != null ? e : Boolean.TRUE);
        rec.put(ERROR_TYPE, e != null ? e.getClass().getName() : "_OTHER");
        rec.put(Spy.ERROR_TYPE, rec.get(ERROR_TYPE));
    }

    // The Span

    /** Begins the Span of {@link #KEY} in the context of {@link #PARENT}, with the attributes in the record. */
    SpyProcessor begin() {
        return spy.subchain(
            tracer.asyncBeginIn(TraceTypes.DB, KEY, PARENT),
            attr(DbMetrics.SYSTEM), attr(DbMetrics.OPERATION), attr(DbMetrics.NAMESPACE), attr(DbMetrics.SERVER),
            attr(PORT), attr(TEXT), attr(BATCH_SIZE), attr(API), attr(ENTITY),
            new AgentAttrs(spy, tracer, KEY, agentAttrs),
            dtrace ? tracer.asyncInject(KEY, Tracer.DFK_CLIENT, null, null) : rec -> rec);
    }

    /** Ends the Span of {@link #KEY} and counts it with the attributes it began with. */
    SpyProcessor end() {
        return spy.subchain(
            attr(OUTCOME), attr(STATUS), attr(ERROR_TYPE),
            label(DbMetrics.SYSTEM), label(DbMetrics.NAMESPACE), label(DbMetrics.OPERATION), label(DbMetrics.SERVER),
            tracer.asyncEnd(KEY, ERR),
            metric.stats(spy, Tracer.ASYNC_DURATION));
    }

    /** Counts a call by the attributes in the record. */
    SpyProcessor count(String timeField) {
        return metric.stats(spy, timeField);
    }

    /** Ends the Span of {@link #KEY} without counting it. */
    SpyProcessor endUncounted() {
        return spy.subchain(attr(ERROR_TYPE), tracer.asyncEnd(KEY, ERR));
    }

    private SpyProcessor attr(String name) {
        return tracer.asyncAttr(KEY, name, name);
    }

    private SpyProcessor label(String name) {
        return tracer.asyncGet(KEY, name, name);
    }
}
