---
layout: docs
title: "Calling Application Objects"
short: "App objects"
comment: "reading application objects without linking to their classes"
doc-level: 2
doc-idx-1: 20
doc-idx-2: 40
---

Application classes are not on the compile class path of an Extension, and a Module must not load them: see
[Class Loading Safety](classloading.md). Yet a processor often has to read something from an object the application
handed over: a request, a statement, a message. The Extension API has three ways to do it, from the simplest to the
most powerful: declarative paths and `Tracer.copyAttrs`, then `Dyn.call`, `Dyn.field` and `Dyn.each`, then
`Dyn.as`. Use the first that does the job.

## Declarative paths and Tracer.copyAttrs

A path names a value reached from a record field through a chain of steps. It appears as `${A.b.c}` in the
expression of `spy.format` and `Tracer.formatAttr`, and as the path arguments of `spy.get`,
`Dyn.get` and `AttrCopy`. The first segment of `${A.b.c}` is a record field (a value fetched by a probe), and each
next segment is one step on the value reached so far:

* on a `Map`, the key; on a `List` or an array, the index (`length` also works on an array);

* on any other object, the first of: a method `getName()`, a method `isName()`, a method `name()`, then the field
  `name`;

* a segment that ends with `()` calls the method of that name (`size()`), a segment that starts with `.` reads the
  field of that name (`.value`).

A missing key or member, an index out of range or a `null` on the way gives `null`. These lookups are cached for each
class and member.

```java
spy.format("URI", "${REQ.requestURI}")
```

When a Module has to copy many name and value pairs of an application object into trace attributes (request
parameters, headers, cookies, messaging properties), do not write a processor: describe the copy with an
`AttrCopy` and pass it to `Tracer.copyAttrs`, which returns the processor. An `AttrCopy` is immutable; every method
returns a new one. It is built from one of three factories that say where the entries are:

* `AttrCopy.map(src, path...)`: a `Map` whose keys are names and whose values are one value or many values (the
  parameter map of a servlet request);

* `AttrCopy.pairs(src, path...)`: elements that have `name` and `value` attributes, such as cookies;

* `AttrCopy.named(names, values, src, path...)`: an object with an attribute that holds the names and a method that
  takes a name and returns its value or values, such as the headers of a request.

`src` is a record field, and `path` leads from its value to the object that holds the entries. The settings that
follow adjust the copy:

* `prefix(prefix)` is put before each attribute name;

* `include(list)` and `exclude(list)` choose names (a plain name or `~regex`; an exclude wins over an include) and
  `ignoreCase()` makes this matching case-insensitive;

* `lowerCase()` lower-cases the copied names (`Locale.ROOT`) after include and exclude matching, so that the header
  `X-Foo` becomes `<prefix>x-foo`, as OpenTelemetry names header attributes;

* `maxLen(n)` truncates values to `n` characters (0 is unlimited);

* `first()` (the default) names the attribute `<prefix><name>` and gives it the first value, `firstIndexed()` names it
  `<prefix><name>.0`, and `all()` creates `<prefix><name>.<i>` for every value;

* `ctxHeaders()` also puts the trace context headers into the record, and `query(recKey)` puts a query string built
  from the first values into the record under `recKey`.

A `null` object copies nothing; values become `String.valueOf(value)`, and a `byte[]` becomes the lower-case hex of
its first 64 bytes. For example, to copy the parameters of a servlet request kept in the record field `REQ`:

```java
ctx.tracer().copyAttrs(AttrCopy.map("REQ", "parameterMap").prefix("http.params.").maxLen(512).first());
```

`AttrCopy` also has getters for its settings; they are for the processor that executes the copy.

## Dyn.call, Dyn.field and Dyn.each

`ctx.dyn()` returns a `Dyn`, safe access to the members of application objects. Everything is by name, and is
resolved on the runtime class of the object the application handed over. The rules that hold for all of its methods:

* No method but `callOrThrow` throws an `Exception` or a `LinkageError` to the caller. A `null` object gives `null` (`each` gives an
  empty `Iterable`).

* Lookups are cached for each class and member, misses included, and only instance members are found.

* A method declared by a public supertype is preferred, so a non-public receiver class works without changing
  accessibility; otherwise the method is made accessible once.

* A member that is not found, or not accessible (for example, members of JDK internals on Java 16 and later), or a
  lookup that hits a `LinkageError`, or a target method that throws, is reported by one warning in the agent log for
  each class and member; the call gives `null`. `Dyn.get` is silent about misses.

The methods:

* `call(obj, name, args...)` calls an instance method, public or not. The first method of that name and number of
  arguments that accepts the arguments is called; `null` fits any reference type, a wrapper object fits its primitive
  type, and there is no widening. It returns the result, or `null` when there is none or the call failed.

* `callOrThrow(obj, name, args...)` calls a method like `call`, but an exception thrown by the method itself reaches
  the caller and is not logged: an unchecked one as it is, a checked one wrapped in
  `java.lang.reflect.UndeclaredThrowableException`. A missing method still gives `null` and one warning. Use it for
  writes whose failure your code handles, such as `CarrierAccess.set` (see Trace headers in
  [Instrumentation](instrument.md)).

* `field(obj, name)` reads an instance field of the class of the object or of a superclass.

* `get(obj, path...)` follows a path with the semantics described above.

* `each(obj)` iterates over an `Iterable`, `Iterator`, `Enumeration`, an array (of objects or primitives, boxed) or a
  `Map` (its entries). Any other object is a single element.

```java
Dyn dyn = ctx.dyn();
Object user = dyn.call(session, "getUser");
for (Object cookie : dyn.each(dyn.call(request, "getCookies"))) {
    // ...
}
```

Use `Dyn.call` and `Dyn.field` for a single access, for private fields, and where the cost of reflection does not
matter. A call to a method that exists is cheap after the first lookup, but it still goes through reflection.

## Dyn.as: a typed view of an application object

When a processor makes several calls on the same object, or runs on a hot path, declare the methods you need as an
interface and let `Dyn.as(Iface.class, obj)` present the object as that interface. The sample does it with the two
methods of a Tomcat request:

File `agent/zorka-ext-sample/src/main/java/com/jitlogic/zorka/ext/sample/SampleRequest.java`:

```java
public interface SampleRequest {

    String getMethod();

    String getRequestURI();
}
```

File `agent/zorka-ext-sample/src/main/java/com/jitlogic/zorka/ext/sample/TomcatSampleModule.java`:

```java
            SampleRequest req = dyn.as(SampleRequest.class, rec.get("REQ"));
            if (req != null) {
                rec.put("SAMPLE", req.getMethod() + " " + req.getRequestURI());
```

The Extension does not link to Tomcat: the interface is its own. `as` returns an implementation that calls the
same-named methods of the object directly (generated glue, bound once for each pair of interface and receiver
class, with no reflection on the call path). The rules:

* The interface must be public and declared by the Extension, by the API or by the JDK. A method that is `static` or
  `default` is left alone.

* A method may take only primitives and JDK types (`java.*` or `javax.*` classes, `Object`, arrays of them) as
  parameters. It may return a primitive, `void`, a JDK type, or another public interface that follows the same rules.
  An interface that breaks a rule makes `as` throw `IllegalArgumentException`: this is a programming error that a
  test finds at once.

* The method names and parameter types must be those of the application's methods. A method the object does not
  have returns `null` (or `0` or `false` for a primitive) and is reported once. A result that is an application
  object is wrapped in turn when the method returns an interface.

* `as(iface, null)` returns `null`, so test the result as the sample does. An object that already implements the
  interface is returned as it is.

* An interface presents methods only. A private field is read with `Dyn.field`, which uses cached reflection.

On a hot path, do not call `as` for every request: make a handle once with `Dyn.view(Iface.class)`, keep it in a final
field (or in a final local variable that the processor captures), and call its `of(obj)`:

```java
private final DynView<SampleRequest> request = ctx.dyn().view(SampleRequest.class);
// in the processor:
SampleRequest req = request.of(rec.get("REQ"));
```

`of(obj)` answers as `as(Iface.class, obj)` does. The handle checks the interface when it is made, so a bad interface
fails there, and it remembers the class of the last object, so it is fastest when the objects are mostly of one class.
It is safe for use by several threads and does not keep an undeployed application in memory. `Dyn.fieldView(name)` is
the same for `Dyn.field`, and `Dyn.pathView(path...)` for `Dyn.get`: silent about misses. Handles exist since Extension API 1.2.

Fallback: when no glue can be generated for a receiver class, `as` logs one warning ("Cannot generate glue ...,
using a proxy") and returns a `java.lang.reflect.Proxy` that forwards each call through `Dyn.call`. The Module works,
more slowly. The interface stays the same.

## Which one to use

* A value that you only copy into an attribute or format into a string: a path or `AttrCopy`. No code, and nothing to
  get wrong.

* One or two reads, private fields, a rarely run processor: `Dyn.call`, `Dyn.field`, `Dyn.each`.

* Several calls on the same object: `Dyn.as`.

* Code that runs for every request: a handle made once with `Dyn.view` (or `Dyn.fieldView` for a private
  field, `Dyn.pathView` for a path). The paths of `spy.get`, `spy.format` and `Tracer.formatAttr` need none: they are
  prepared when the processor is made.

Whatever you choose, application objects are reached only through `Dyn`, paths and `AttrCopy`; a Module never casts
to an application type, never uses `Class.forName` and never calls reflection of its own. See
[Class Loading Safety](classloading.md).
