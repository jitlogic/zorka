# Application annotations: design

Status: **accepted 2026-12-24**, implemented in 3.0. For application developers see the [guide](../ANNOTATIONS_GUIDE.md) and the
[reference](../ANNOTATIONS_REF.md); they define the behaviour. This document covers the agent side.

## Overview

Application developers mark methods with annotations from `agent/zorka-annotations`. When a class is loaded, core finds the
annotations in its bytecode and passes them as plain data to the built-in Module `annotations`. The Module returns ordinary
spy definitions, built with the same API as every other Module.

```
class loading -> core: does the class mention the annotation package?   no -> nothing more happens
                    | yes
                    v
                 core: reads annotations and parameter names of its methods
                    v
                 Module: checks them, returns spy definitions per method
                    v
                 core: instruments these methods as usual
```

## The library

- Annotations and two enums; Java 8 bytecode, no dependencies, Apache-2.0 (the agent is GPLv3, this jar is compiled into
  other people's applications).
- `CLASS` retention: the annotations are in the class file but never loaded. The application runs without the jar.
- Defaults of members are not in the application's class file. The Module keeps its own copy, and a unit test compares it
  with the library.

## Changes outside the Module

Everything else is built from the existing API. These changes can't be avoided:

| Change | Why |
|---|---|
| Core: annotation callback, Extension API 1.2 | `Spy.byMethodAnnotation` passes neither annotation values nor parameter annotations. With class pattern `**` it also rewrites every loaded class and registers a `SpyContext` per method, because method annotations are read after that decision. |
| Tracer: a Span with an expected exception | `TraceGroupRules.submit` marks a Span failed whenever an exception escaped it, so `@Failure(ignore)` could not work for Spans. A Module gets a call that marks the current exception as expected. |
| Wire flag and zico: the same exception | zico's `ErrorRule` also counts any exception held by the Span's Method Call. A new `TRACE_END` flag, set by the call above, makes it leave the Span out; the exception itself is still shown. |
| Tracer: begin a Span unless the frame has one | Another Module may have begun a Span on the same method; `traceBegin` then logs an error on every call. The new form tells the Module instead. |
| `TraceTypes.APP` and zico | No Trace Type fits business code. zico shows `app.operation` for it, and as the last choice for the other types. |

### Annotation callback

```java
// Spy
void onAnnotations(String annotationPackage, AnnotationHandler handler);

public interface AnnotationHandler {
    /** Called once per method with a body, while its class is loaded. An empty list leaves the method alone. */
    List<SpyDefinition> instrument(AnnotatedMethod method);
}

public interface AnnotatedMethod {
    String className();
    String methodName();
    String descriptor();
    int access();
    List<AnnotationData> classAnnotations();
    List<AnnotationData> annotations();
    List<AnnotationData> parameterAnnotations(int parameter);
    /** Null where the class file has no name. */
    String parameterName(int parameter);
}

public interface AnnotationData {
    String type();
    /** Only members present in the class file. Enums, classes: names; nested annotations: AnnotationData. */
    Map<String, Object> values();
}
```

- **Gate.** Core searches the class file for the package's descriptor prefix. Only a class that has it is parsed once more
  (`SKIP_FRAMES`), before the transforming pass, for annotations and parameter names. Names come from `MethodParameters`, else
  from `LocalVariableTable`.
- **Generated methods.** Bridge and synthetic methods are skipped: javac copies annotations to bridge methods, so calls would be
  counted twice.
- **Matching.** Returned definitions apply to exactly that method and carry no matchers. They are added after those of other
  Modules and are not registered by name, so they trigger no retransformation.
- **Lifetime.** Definitions are kept per class loader (weakly), class and method, so that retransforming a class reuses them.
  They go when the Module stops. When a class loader is collected, its definitions and their `SpyContext`s, which the
  transformer holds strongly, are removed too.
- **Safety.** An exception in the handler is logged and leaves the class to the other definitions. No class is loaded and no
  annotation type is resolved.

## The Module

Package `com.jitlogic.zorka.instrument.annotations`, id `annotations`. `InitModule` creates it at start: a Module Trigger
can't, as annotation classes are never loaded.

One spy definition per method, whatever the number of annotations:

| Stage | Work |
|---|---|
| enter | Fetch only the parameters that are used. Write the `SPAN` values known by now, begin the Span if `@Trace.when` allows, write `app.operation` and the `TRACE` values known by now, read the other entry values. Take the time last. |
| return, error | Take the time first. Fetch the result or the exception if it is used or the outcome needs it. Decide the outcome, write the remaining attributes, mark the Span failed or the exception expected, update each metric. |

Return and error have a processor each instead of a common one on submit, so each knows how the method ended. A stage without
work has neither probe nor processor.

Everything that can be done once is done while the class is loaded: `MethodPlan` checks the annotations, reports mistakes
and builds an immutable `MethodProbe`, which runs on the application's threads. What a call reads is kept in one object in
its record, so a value with two targets is read once. Without a Span on the thread there is no Call Tree, and values that go
only there are not read.

- Each output is isolated: a failure in one never stops another, and nothing reaches the application.
- A method that has annotations but no output, such as `@TracePoint` or a lone `@Failure`, gets an empty definition: the
  tracer already traces methods with a definition.
- `Tracer.traceBeginIfNone` sets only the marker. A Span begun here then gets what `Tracer.begin` and the Probes of other
  Modules give theirs: `component`, `thread.id`, `thread.name`, the agent attributes, and with distributed tracing a
  context (`injectContext`, `DFK_COMPONENT`, no carrier), without which zico gives it a trace of its own.
- `SPAN` values are written before the Span begins, because later `Tracer.attr` finds the method's own Span. That is why
  they can't use the result on a method with `@Trace`.
- When the frame already has a Span of another Module, that Span gets `app.operation` and all attributes, and
  keeps its Trace Type, agent attributes and context.
- A failed outcome marks a Span only when `@Trace` applies to the call, so that the method has one: `Tracer.newFlags` would
  otherwise mark the nearest, such as the HTTP request. `@Failure(when)` on a method whose Span another Module began, but
  without `@Trace`, therefore counts in the metrics only.
- `@Failure(ignore)` has no effect on a Span that another Module began on the method: some Modules, such as Quartz, mark the
  error themselves.
- A failed outcome sets only `ERROR_MARK`, not `SUBMIT_TRACE` as `Tracer.markError()` does, so short calls are dropped
  whether they failed or not.
- `@Counter.add` is rounded, as `CounterMetric.add` takes a `long`; a `double` counter would be another core change.
- Metric handles are declared once per name and shared between methods. The label names are sorted, as the arguments of
  Zabbix keys must not depend on which class is loaded first.
- A skipped label keeps its name in the metric, without values. Otherwise the metric would disagree with correct
  declarations of the same name in other classes.
- Names are checked as Prometheus writes them, since one repeated label or malformed name costs the whole scrape. The
  conversion is core's `MetricNames`, reached through `MetricsModule`, which also compares a new metric with all declared
  ones. An agent metric declared after the annotated class was loaded is not covered.
- Distinct label values are counted per metric label in a bounded set, below `metrics.series.max`.

### Text

`expr`, `@Trace.value` and `@Failure.type` use the existing formatter (`Spy.format`, which is `RecordTemplate`) unchanged. It
was checked by running it on about 50 cases:

| Finding | Consequence |
|---|---|
| A failing getter, a missing field and a throwing `toString()` never raise an exception | safe to use on application objects |
| An unknown first name gives `null` silently, also `${ x }` with spaces | the Module checks names when the class is loaded and warns |
| `${x~abc}` throws at every call | the Module checks the length when the class is loaded |
| A missing value gives the text `null` | kept, documented; a value using `result` is skipped when the method threw |
| The result is always text | attributes without `expr` and conditions read raw values instead |
| Private fields are readable | documented with a warning about secrets |
| No escape for `${`, no `}` in a default, arrays shown as type and hash | documented limits |

Extending the formatter was rejected: it would change the DSL of every Module.

### Conditions and numbers

One small evaluator in the Module (tokenizer, precedence parser, tree of nodes), parsed once when the class is loaded. Operands
are read through `Dyn.pathView` handles made when the class is loaded, which follow the same rules as the formatter and keep
types. No scripting and no generated code.

## Differences from the first draft

- Values are recorded where they are: `@Attr` on the parameter replaces `@Arg` + `@Bind` + `@TraceAttr` + `@Label`.
- `@Bind`, `@Arg`, `@Context` and `@Guard` are gone.
- `@Trace` takes the operation name; the category is optional.
- Existing formatter and getters instead of a new language limited to public fields.
- Conditions with arithmetic, `||` and parentheses instead of a conjunction of tests.
- Labels need no allowlist: distinct values are limited by the agent.
- `on = Outcome...` and `@Failure(ignore)` for the common cases.

## Limits of the first version

- Only the local tracer is supported for Spans and attributes. Metrics don't need `tracer = yes`; with the streaming tracer they
  reach Zabbix only.
- Asynchronous results are not followed, values are not passed between methods, and nested calls of the same metric are each
  counted.
- There is no check at compile time.

## Tests

- Core: `AnnotationReaderUnitTest`, `AnnotationCallbackUnitTest` (overloads, bridge methods, a class without the annotations
  comes out of the transformer unchanged), `AnnotationLifetimeUnitTest` (retransformation, two class loaders, a closed
  registration) and `AnnotationModuleUnitTest`. `ExpectedErrorUnitTest` and `ErrorRuleTest` cover the Span with an expected
  exception, in the agent and in zico.
- Module: unit tests on compiled classes (`com.jitlogic.zorka.instrument.annotations`): every annotation, values and
  expressions, hostile application objects, names that Prometheus can't have, and every reported mistake.
- Documents: `DocExamplesUnitTest` compiles the Java examples of the guide and the reference and loads them through the agent.
- e2e: `annotated-orders-app` with the agent; Spans in zico, metrics in Prometheus and Zabbix, same responses as without it.
- Overhead: a perf scenario, tuned first and measured afterwards.
