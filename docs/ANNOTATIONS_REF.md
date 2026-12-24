# Zorka annotations: reference manual

Package `com.jitlogic.zorka.annotations`, artifact `com.jitlogic.zorka:zorka-annotations`. For an introduction see the
[guide](ANNOTATIONS_GUIDE.md).

## Overview

| Annotation | On | Repeatable | Effect |
|---|---|---|---|
| [`@Trace`](#trace) | method | no | a span per call |
| [`@TracePoint`](#tracepoint) | method, class | no | the method appears in the call tree |
| [`@Attr`](#attr) | parameter, method | yes | records an argument or the result |
| [`@Timed`](#timed) | method | yes | number, duration and errors of calls |
| [`@Counter`](#counter) | method | yes | counts calls or adds up a number |
| [`@Gauge`](#gauge) | method | yes | keeps the last value |
| [`@Label`](#label) | inside a metric | – | a label of that metric |
| [`@Failure`](#failure) | method | yes | changes which calls count as failed |

Annotations work on methods with a body, of any visibility, static ones and default methods of interfaces included. On
constructors the compiler rejects them; on abstract and native methods they have no effect. They are not inherited by
overriding or implementing methods. Their order doesn't matter, except that `@Failure` conditions are tried from the top.

## @Trace

| Member | Type | Default | Meaning |
|---|---|---|---|
| `value` | text | required | operation name, recorded as the attribute `app.operation` |
| `type` | String | `"app"` | category, one of the [Trace Types](install/common/names.md): `app`, `http`, `db`, `messaging`, `rpc`, `graphql`, `websocket`, `job`, `async`, `integration`, `mail`, `startup`, `spring`, `breaker` |
| `minDurationMs` | long | `-1` | shortest call kept as a trace of its own; `-1`: `tracer.min.trace.time` |
| `when` | condition | `""` | checked on entry; when false, no span begins |

If the agent already begins a span on the same method, for example on `execute` of a Quartz job, there is no second one: that
span gets `app.operation` and the attributes, `SPAN` values included, and keeps its own type and shortest duration.

`value` and `when` can use parameters and `self` only. A call that begins no span is still in the call tree, and its
attributes go there, without `app.operation`.

## @TracePoint

No members. On a class it covers the public methods declared in that class, static ones included, but not constructors,
inherited methods or methods the compiler generated.

It is implied by every other annotation on a method, unless that has a [mistake](#mistakes). Methods faster than
`tracer.min.method.time` are left out of the call tree together with their attributes, unless an exception left them. `@Failure` makes no difference here.

## @Attr

| Member | Type | Default | Meaning |
|---|---|---|---|
| `value` | String | required | attribute name, or label name with `METRICS` |
| `expr` | text | `""` | the value; empty: the argument or the result itself |
| `to` | `Target[]` | `TRACE` | where the value goes |
| `allow` | String[] | `{}` | values allowed as a label, others become `_OTHER`; traces get the real value |

| `Target` | The value goes to |
|---|---|
| `TRACE` | the span the method begins, otherwise the method in the call tree |
| `SPAN` | the span around the method, never the one it begins itself; without one it is not recorded |
| `METRICS` | a label of every metric of the method |

- zico also lists the values of a method without a span with the attributes of the span it ran in.
- Without `expr` a primitive number or its wrapper, a boolean or a text keeps its type; anything else, `BigDecimal`
  included, is recorded as text, and null is not recorded. With `expr` it is always text.
- A value that uses `result` is recorded only when the method returns, one that uses `error` only when it throws. One that
  uses both is always recorded.
- With several calls inside one span, the last `SPAN` value wins.
- On a method with `@Trace`, a `SPAN` value can't use `result`, `error` or `time`; see [below](#results-on-the-surrounding-span).
- On a `void` method `@Attr` needs an `expr`.
- `METRICS` needs a metric on the same method.

### Results on the surrounding span

`SPAN` values are written before the method's own span begins, because afterwards the agent finds only that span. The result,
the exception and the duration aren't known yet at that point. So on a method with `@Trace` they can't go to the surrounding
span; arguments can.

Wrong: the agent skips this `@Attr` with a warning, and `order.status` is not recorded anywhere:

```java
@Trace("place-order")
@Attr(value = "order.status", expr = "${result.status}", to = Target.SPAN)
public Receipt place(Order order) {
    return process(order);
}
```

Corrected: without `to`, the value is recorded on the `place-order` span itself:

```java
@Trace("place-order")
@Attr(value = "order.status", expr = "${result.status}")
public Receipt place(Order order) {
    return process(order);
}
```

If the surrounding span must have the value, put the `@Attr` on a method without `@Trace` that is called inside that span and
returns the value, for example the caller of `place`:

```java
@Attr(value = "order.status", expr = "${result.status}", to = Target.SPAN)
public Receipt submit(Order order) {
    return place(order);
}
```

## Metrics

Members of `@Timed`, `@Counter` and `@Gauge`:

| Member | Type | Default | Meaning |
|---|---|---|---|
| `value` | String | required | metric name |
| `family` | String | `""` | prefix of the Zabbix keys; empty: the metric name without a final `.duration` |
| `labels` | `Label[]` | `{}` | labels of this metric only |
| `on` | `Outcome` | `ANY` | which calls: `ANY`, `SUCCESS` or `ERROR` |
| `when` | condition | `""` | which calls are measured; values are read as described at [Names](#names) |

Metrics don't need `tracer = yes`; for the streaming tracer see [Limits](#limits). The same metric may be declared on several
methods if kind, unit, family and label names agree; otherwise the later declaration is skipped with a warning. The order of
the labels doesn't matter: the arguments of Zabbix keys are always sorted by label name. The first declaration counts until
the agent is restarted or reloaded.

Begin metric names and families with a prefix of the application, such as `app.`: the first declaration of a name counts,
also against the agent's own metrics, which can go missing otherwise. Two metrics can't have the same family: the later one
gets no Zabbix keys, with an error in the log. So `@Timed("app.order.place.duration")` and `@Counter("app.order.place")`
need a `family` on one of them.

### @Timed

No further members. Duration with an error count by `error.type`, whose values are limited like those of a label without
`allow`. Prometheus gets the duration in seconds, under the name converted by its rules, `app_order_place_duration_seconds`
for `app.order.place.duration`. Zabbix gets `app.order.place.calls[...]`, `.errors`, `.time` (total time, in milliseconds),
`.max` (longest call of the last collection interval, in milliseconds) and the other
[Zabbix family keys](install/monitor/metrics.md#zabbix-family-keys).

### @Counter

| Member | Type | Default | Meaning |
|---|---|---|---|
| `add` | number | `"1"` | what to add; a missing or negative value, or one that is not a number, is not counted; fractions are rounded to the nearest whole number |
| `unit` | String | `"1"` | unit in UCUM notation, for example `{item}` or `By` |

In Prometheus the name ends in the unit, unless that is `1` or in braces, and `_total`. The Zabbix key is the family with
`.count`, for example `app.order.items.count[...]`.

A counter holds whole numbers. For amounts, count the smallest unit: `add = "${order.total} * 100"` with the unit `{cent}`.

### @Gauge

| Member | Type | Default | Meaning |
|---|---|---|---|
| `sample` | number | `"${result}"` | the new value; a missing one, or one that is not a number, leaves the gauge as it is |
| `unit` | String | `"1"` | unit in UCUM notation |

In Prometheus the name ends in the unit, `_ratio` for the default `1`; a unit in braces such as `{order}` adds nothing.
The Zabbix key is the family with `.value`.

### @Label

| Member | Type | Default | Meaning |
|---|---|---|---|
| `value` | String | required | label name; [some](#names-in-prometheus) are reserved |
| `expr` | text | required | label value; a constant is allowed |
| `allow` | String[] | `{}` | allowed values, others become `_OTHER` |

Without `allow` the agent keeps the first `annotations.label.values.max` distinct values of a label and reports later ones as
`_OTHER`. When a label has no value because the method threw (or returned), the label is left out.

A label with a mistake is skipped alone: the metric is still recorded, without a value for that label. Its name still counts
when the metric is compared with other declarations, unless the name itself is the mistake (empty, reserved, repeated or
beginning with a digit).
When `@Attr` and `@Label` give a metric the same label, the `@Label` is the repeated one.

### Names in Prometheus

Prometheus gets every character outside `[A-Za-z0-9_]` as `_`. Names are checked in that form, because one
invalid name makes it reject all metrics of the agent. These are mistakes, also when Prometheus is not used:

- a metric or label name that begins with a digit;
- two labels of a metric that become equal, such as `order.id` and `order_id`;
- a reserved label: `error.type`, the attributes the agent adds to every sample (`host.name`, `process.pid` and those of
  `agent.attrs.*`), `__name__`, and for a `@Timed` also `le`, whether from `@Label` or `@Attr`;
- a metric that becomes equal to another one, its unit and the endings `_bucket`, `_count` and `_sum` of a `@Timed`
  included: after `@Counter("app.order")`, `@Counter("app_order")` is skipped.

## @Failure

| Member | Type | Default | Meaning |
|---|---|---|---|
| `when` | condition | `""` | a normal return that matches counts as failed |
| `type` | text | `""` | `error.type` of those calls; empty: `_OTHER`; limited like a label |
| `ignore` | Class[] | `{}` | exceptions, with subclasses, that don't count as failures |

By default a call fails when an exception leaves the method, with the exception's class name as `error.type`. With several
`@Failure` annotations the first matching `when` gives the type. An ignored exception is still shown on the method in the
call tree, but the span of that method and the metrics don't count it as an error. A span further out that the exception also
leaves is judged on its own.

A span that `when` marks as failed also gets the attribute `error.type`, with the real value.

Only a span that belongs to the method is marked, never one around it:

- Without `@Trace`, or when its `when` is false for the call, `@Failure` matters to the metrics only.
- When the agent already begins a span on the same method, `when` marks that span if the method also has `@Trace` and it
  applies to the call. `ignore` has no effect on such a span: whether an exception is an error there is up to the
  instrumentation that began it.

A failed call is not kept longer than others: a trace shorter than its limit is dropped, failed or not.

## Expressions

### Names

| Name | Value | Available |
|---|---|---|
| `arg` | the annotated parameter | on a parameter |
| `arg1`, `arg2`, … | parameters by position | everywhere |
| a parameter's name | that parameter | if compiled with `-parameters` or with local variable information (`-g`) |
| `self` | the object the method is called on | instance methods |
| `result` | the returned value; unknown in `void` methods | after a normal return |
| `error` | the exception | after an exception |
| `time` | duration in milliseconds, with fractions | when the method ends |

The names in this table win over a parameter of the same name; use its position then. An expression with parameters and
`self` only is read when the method is entered, any other when it ends. So `when = "${order.status} == 'PAID'"` sees the
status from before the call, even if the method changes it.

### Paths

`${name.step.step}`. Each step reads one of:

- a public getter, a public method of that name, or a field, private fields included: `${arg.customer}` tries `getCustomer()`, `isCustomer()`,
  `customer()` and the field;
- a method without parameters: `${arg.items.size()}`;
- an element of a list or an array, by index: `${arg.items.0.sku}`;
- a map entry, by text key: `${arg.headers.host}`.

On maps and lists a plain step is always a key or an index, so their size is `size()`, not `size`; arrays have `length`.

### Text

Used by `expr`, `@Trace.value` and `@Failure.type`. This is the string formatter of Zorka's modules, unchanged.

| Form | Meaning | Example |
|---|---|---|
| `${a}` | the value as text | `${arg.id}` |
| `${a:text}` | `text` when there is no value; `${a:}` gives an empty text | `${arg.tier:standard}` |
| <code>${a&#124;b}</code> | the first that has a value | <code>${arg.nick&#124;arg.name}</code> |
| `${a~20}` | at most 20 characters | `${arg.comment~20:none}` |

Its limits:

- **A missing value without a default becomes the text `null`.** A getter that throws counts as missing.
- No spaces inside `${ }`: `${ arg.id }` is reported as an unknown name.
- No calculations and no methods with parameters inside `${ }`. Such text, as in `${order.total>1000}`, is read as the name
  of a step (it may be a map key): the value is missing and nothing is logged. Write `${order.total} > 1000`.
- The default comes last. Everything after `:` belongs to it, `|` and `~` included, but it can't contain `}`.
- A literal `${` can't be written. A `$` alone is ordinary text.
- Objects are written with `toString()`; if that throws, the text is `<ERR: ...>`. Arrays give only their type and a number, so
  pick an element or `length`.

Texts longer than `annotations.text.max` are cut.

### Conditions and numbers

Used by `when`, `@Counter.add` and `@Gauge.sample`.

| Operators, strongest first | |
|---|---|
| `!` `-` (sign) | |
| `*` `/` `%` | |
| `+` `-` | |
| `<` `<=` `>` `>=` | |
| `==` `!=` | |
| `&&` | |
| <code>&#124;&#124;</code> | |

Parentheses work as in Java. Operands are `${...}`, numbers, `true`, `false`, `null`, and texts in single or double quotes.
Quoted texts have no escapes, so one can't contain its own quote, and `${...}` inside it is plain text.

- Inside `${...}` everything from the text form works, but the value keeps its type. A default is a text, or a number if it
  looks like one: `${x:true}` gives the text `true`, not a boolean, so `when = "${x:true}"` is false when `x` is missing.
  `~` cuts texts only.
- `==` compares texts by content. An enum constant equals the text of its name. Otherwise values of different kinds, such
  as a text and a number, are not equal: a text is never turned into a number.
- `<`, `<=`, `>` and `>=` compare numbers only; with anything else they are false.
- Whole numbers are calculated as `long`, so `5 / 2` is 2; others, `BigDecimal` included, as `double`.
- `+` only adds numbers. Arithmetic on anything else, and dividing by zero, give a missing value.
- With a missing value, `== null` is true, `!= null` is false and every other comparison is false. `!${x}` is also false then,
  but `!(${x} > 5)` is true, as the comparison in it is false.
- A condition that can't be evaluated is false.

## Settings

In `zorka.properties`:

| Key | Default | Meaning |
|---|---|---|
| `annotations.instrument` | `yes` | switches the annotations on or off |
| `annotations.exclude` | empty | class patterns whose annotations are ignored, for example `com.example.legacy.**` |
| `annotations.label.values.max` | `50` | distinct values kept for each label without `allow` |
| `annotations.text.max` | `1024` | longest text of an attribute or label |

Class patterns match the whole class name, package included, with `$` before a nested class: `*` stands for letters, digits
and `_`, so it stays within one package and one class name, `**` for anything. A pattern that begins with `~` is a regular
expression.

## Mistakes

The agent checks annotations when it loads the class. It logs one warning with class, method, annotation and reason, and
skips that annotation only; the application and the other annotations go on. Reported are unknown names, malformed
expressions, unknown Trace Types, `result`, `error` or `time` in `@Trace`, a reserved or repeated label, a metric that is
declared differently elsewhere, an empty name of an attribute, metric or label, names that Prometheus
[can't have or can't tell apart](#names-in-prometheus), and the cases listed at `@Attr`. An `@Attr`
with several targets is skipped for all of them. The same class loaded again, for example by a second deployment, doesn't
repeat the warning.

## Limits

- Spans and attributes need the local tracer (`tracer.type = local`, the default). With the streaming tracer
  (`tracer.type = streaming`) metrics reach Zabbix but not Prometheus, also with `tracer = no`.
- Asynchronous methods are measured until they return, not until their `CompletableFuture`, `Mono` or `Flux` completes.
- Methods the compiler generated, such as bridge methods, are ignored.
- After the agent is reloaded, classes already loaded lose the effect of their annotations until they are loaded or
  retransformed again. The reload retransforms the classes the tracer traces, at most ten a second: with
  `tracer = yes` they get the effect back, in a large application only after minutes. With `tracer = no`, for a class
  excluded from the tracer, and for methods declared in an interface, that takes a restart.
