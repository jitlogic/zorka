# Monitoring your code with Zorka annotations

The Zorka agent traces web requests, database calls, messaging and more by itself. With `zorka-annotations` you add your
own business logic: you mark a method, and the agent records it. Your code calls no Zorka API, and without the agent the
annotations do nothing.

This guide goes through common tasks. Every member, default and rule is in the
[reference manual](ANNOTATIONS_REF.md); a complete application is in
[`samples/annotated-orders-app`](../samples/annotated-orders-app/README.md).

## Setup

Add the library to your application. Only the compiler needs it:

```xml
<dependency>
    <groupId>com.jitlogic.zorka</groupId>
    <artifactId>zorka-annotations</artifactId>
    <version>3.0.0-SNAPSHOT</version>
    <scope>provided</scope>
</dependency>
```

With Gradle: `compileOnly("com.jitlogic.zorka:zorka-annotations:3.0.0-SNAPSHOT")`. The library is under the Apache License 2.0
and needs Java 8 or later.

Then run the application with the [Zorka agent](install/common/start.md). Annotations are on by default. Spans and
attributes also need the tracer (`tracer = yes`); metrics work without it.

## Trace an operation

```java
@Trace("place-order")
public Receipt place(Order order) {
    return process(order);
}
```

Each call becomes a span named `place-order`, with the calls made below it. Inside a web request it is a child of the
request's span; elsewhere it starts a trace. zico's span list shows the child only with distributed tracing on
(`tracer.distributed = yes`); without it the span is listed on its own, and only the request's call tree shows the nesting.

For jobs that your own code schedules, say so with the category:

```java
@Trace(value = "order-report", type = "job")
public void report() {
    writeReport();
}
```

Spring `@Scheduled` methods and Quartz jobs don't need this: the agent traces them itself. Add your values to their span with
`Target.SPAN`, described below.

A trace that starts at your method is sent only when it takes at least `tracer.min.trace.time`, one second by default. Set
`minDurationMs = 0` to keep every call.

## Show a method without a span

Most methods don't need a span of their own. `@TracePoint` makes a method visible in the call tree of the current trace; on
a class it covers all public methods the class declares:

```java
@TracePoint
public class PriceCalculator {
    public int price(int quantity) {
        return quantity * 10;
    }
}
```

Methods faster than `tracer.min.method.time` (0.25 ms by default) are left out of the call tree, as everywhere in Zorka.

## Record arguments and results

Put `@Attr` on what you want to record. On a parameter it records the argument, on a method the result:

```java
@Attr("order.accepted")
public boolean submit(@Attr("order.id") String id) {
    return !id.isEmpty();
}
```

For a field of an object, add an expression. `arg` is the annotated parameter:

```java
@Trace("place-order")
@Attr(value = "order.status", expr = "${result.status}")
public Receipt place(
        @Attr(value = "order.id", expr = "${arg.id}")
        @Attr(value = "order.customer", expr = "${arg.customer.name} (${arg.customer.tier:standard})")
        Order order) {
    return process(order);
}
```

`expr` is a text with `${...}` in it. `:standard` is used when there is no value. A path reads getters, fields, record
components, map keys and list indexes.

You don't need `@Trace` or `@TracePoint` next to `@Attr`: the method becomes visible anyway. To put the value on the
surrounding span instead, for example to find a web request by order id, use `Target.SPAN`:

```java
public Receipt find(@Attr(value = "order.id", to = Target.SPAN) String id) {
    return load(id);
}
```

On a method with `@Trace` this works for arguments, but not for the result; see the
[reference](ANNOTATIONS_REF.md#results-on-the-surrounding-span) for an example.

## Measure time and errors

```java
@Timed("app.order.place.duration")
public Receipt place(Order order) {
    return process(order);
}
```

This gives the number of calls, their duration and the errors: in Prometheus, with the duration in seconds, and under Zabbix
keys that start with `app.order.place`, with times in milliseconds. Prometheus is off by default; see
[how to switch it on](install/monitor/metrics.md#prometheus-scrapping-mode). Start metric names with a prefix of your own,
such as `app.`.

To split a metric by some value, make the value a label. `Target.METRICS` adds it to every metric of the method, and the
same annotation can feed the trace too:

```java
@Timed("app.order.place.duration")
public Receipt place(
        @Attr(value = "order.channel", expr = "${arg.channel}", to = {Target.TRACE, Target.METRICS}) Order order) {
    return process(order);
}
```

**A label must have few distinct values.** Every new value makes a new time series, so never use ids, names, URLs or SQL.
List the allowed values with `allow` if you can. Otherwise the agent keeps the first 50 and reports the rest as `_OTHER`.

## Count things

```java
@Counter("app.order.placed")
@Counter(value = "app.order.rejected", on = Outcome.ERROR)
@Counter(value = "app.order.large", when = "${order.total} > 1000")
@Counter(value = "app.order.items", add = "${order.items.size()}", unit = "{item}")
public Receipt place(Order order) {
    return process(order);
}
```

Here `order` is the parameter's name. That works when your build keeps parameter names, which Maven and Gradle do by
default. `${arg1.total}`, the first parameter, always works.

A gauge keeps the last value, by default the method's result:

```java
@Gauge(value = "app.order.pending", unit = "{order}")
public int pending() {
    return countPending();
}
```

## Conditions

`when` is written like Java, with `${...}` for values:

```java
@Trace(value = "charge", when = "${arg2} >= 100")
@Counter(value = "app.payment.vip", when = "${customer.tier} == 'gold' && ${amount} > 50")
public boolean charge(Customer customer, int amount) {
    return amount < 5000;
}
```

Use single quotes for text, so that you don't have to escape double quotes. `@Trace` decides when the method is entered, so
its condition can't use the result.

## Decide what a failure is

A call fails when an exception leaves the method. `@Failure` changes that for the span and the metrics:

```java
@Trace("place-order")
@Timed("app.order.place.duration")
@Failure(when = "${result.status} == 'REJECTED'", type = "rejected")
@Failure(ignore = OrderNotFoundException.class)
public Receipt place(Order order) {
    return process(order);
}
```

Your application still gets the same result or exception.

## Things to know

- **Expressions call your getters.** A getter that loads data lazily will load it, and one with side effects will have them.
  An exception in a getter counts as a missing value.
- **Do not record secrets.** Expressions can read private fields too, and whoever can open traces sees the values.
- **Asynchronous methods** are measured until they return, not until their `CompletableFuture`, `Mono` or `Flux` completes.
- **Annotations cost a little on every call**, about 0.02 ms of CPU time per annotated call in our sample application. That
  hardly matters in a method that queries a database: with 1 to 10 ms of simulated database time per request and CPU to
  spare, requests were less than 1 % slower. But don't annotate tiny methods that run thousands of times per request.
- **The annotations of a `synchronized` method are evaluated while its lock is held.** Keep them few when many threads wait
  for that lock.
- **Annotations are not inherited.** Annotate the method that runs, not the interface or the overridden method.
- **Calls inside a class count too.** Unlike Spring's proxies, the agent sees `this.place(...)` and private methods.
- **Code shrinkers** such as ProGuard must keep `RuntimeInvisibleAnnotations` and `RuntimeInvisibleParameterAnnotations`.

## When nothing shows up

1. Look for `annotations` in the agent's log. A mistake in an annotation is reported once with class, method and reason,
   for example an unknown name in an expression. Only that annotation is skipped.
2. Check `tracer = yes` for spans and attributes.
3. Set `tracer.min.trace.time = 0` and `tracer.min.method.time = 0` for a test: the call may just be too short.
4. Calls missing from a large call tree, often of the first requests after a start, may be over the limit
   `tracer.max.trace.records` (4096 by default).
5. Check that the class doesn't match `annotations.exclude`.
6. Zabbix keys exist once the class is loaded; Prometheus shows a metric after the first call and the next collection
   (every 10 s by default). Prometheus needs `zorka.http = yes` and `prometheus = yes`, and gets nothing from the
   streaming tracer.
