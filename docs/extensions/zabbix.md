---
layout: docs
title: "Zabbix Keys and JMX"
short: "Zabbix"
comment: "ZabbixKey methods and the JMX facade"
doc-level: 2
doc-idx-1: 20
doc-idx-2: 50
---

A Zabbix Key is a function that a Module exports and that Zabbix calls under a dotted name such as `sample.requests`.
A Module declares one by annotating a public method with `@ZabbixKey`. The Module reads values with the JMX facade
`ctx.jmx()` (`Jmx` and `JmxQuery`), which also builds Zabbix discovery documents.

## @ZabbixKey

`@ZabbixKey("<full key name>")` on a method of a Module makes the method the provider of that key, as in the sample:

File `agent/zorka-ext-sample/src/main/java/com/jitlogic/zorka/ext/sample/TomcatSampleModule.java`:

```java
    /** @return the number of requests seen since this Module was created */
    @ZabbixKey("sample.requests")
    public long requests() {
        return requests.get();
    }
```

The rules for a key method:

* It is a public instance method that does not return `void`. Anything else is rejected when the Module is created:
  the agent logs it and counts it in the diagnostics counter `CONFIG_ERRORS` and in the configuration errors of the
  Extension.

* The key name is the full name, and for an Extension it starts with the Extension id and a dot: the key of the
  sample Extension is `sample.requests`. A key that does not is refused. A key whose
  name is taken by another Module or by the agent is refused too, and a key of a built-in Module wins over a key
  of an Extension with the same name.

* One method for each key name. A name given to more than one method (an overloaded key) is a configuration error
  and none of them is registered. A method that a subclass overrides is judged on the overriding method.

* The parameters are of these types only: `String`, `Object`, `int`, `long`, `double`, `boolean` and the wrappers
  `Integer`, `Long`, `Double` and `Boolean`. The last parameter may be varargs, `String...` or `Object...`. A method
  with any other parameter type is rejected.

* The agent scans a Module once, when it is created. The keys of a Module are dropped when the Module Registry stops
  (on reload), and registered again when the Module is created again.

* A request never creates a Module. The key of a Module that has not been created yet (its Module Trigger has not
  fired) does not exist: the answer is `ZBX_NOTSUPPORTED`.

## Request syntax and argument conversion

A request has the form `name[arg1, arg2, ...]`:

* A token in double quotes is a string, taken as is (a quote cannot appear inside it). Any other token is raw text,
  trimmed, and ends at a comma or the closing bracket. There are no expressions and no nested calls.

* In the key name, `__` stands for a dot, so `sample__requests[]` is `sample.requests[]`.

* When the agent has the key `zorka.prefix`, the first argument must be the prefix or `*`, and is removed before the
  key sees its arguments; a request with another prefix is not answered by this agent.

The agent converts each argument to the type of the parameter:

* `String`: the text;

* `int`, `long` and `double` (and the wrappers): the text parsed as that number;

* `boolean`: `true`, `yes` or `1` give true, `false`, `no` or `0` false (in any case);

* `Object`: an unquoted token that is an integer becomes an `Integer` (a `Long` if it is too large) and an unquoted
  token that is a decimal number becomes a `Double`; anything else, and every quoted token, is a `String`;

* a trailing varargs parameter takes all the remaining arguments, converted to its element type.

A key accepts a number of arguments from the number of its parameters (without a varargs parameter, exactly that
many; with one, at least the number of parameters minus one).

## Results and ZBX_NOTSUPPORTED

The key's result is returned to Zabbix as text with `toString()`. A key method returns what it has; a number, a
`String`, or a JSON document built by the Module (for discovery).

The agent answers `ZBX_NOTSUPPORTED` in these cases. When the cause is a request problem, the answer has the short
message after `ZBX_NOTSUPPORTED` and a NUL character.

* `invalid key syntax`: the request does not follow the syntax above.

* `unknown key`: no registered key has the name, because the name is wrong, the Module that exports it has not been
  created, or the key was refused.

* `wrong number of arguments` and `invalid argument N: <type> expected`: the arguments do not fit the parameters (N
  counts from 1).

* `extension <id> tripped`: the key belongs to a Tripped Extension, see below.

* The method returned `null`.

* The method threw an exception, or did not answer within the request timeout (`zorka.req.timeout`, default 10000
  milliseconds). The agent logs the error.

An exception thrown by the key method of an Extension is also counted as an error of the Extension, and can trip it:
see [Policy Check and Protections](policy.md). A timeout is not counted as an error of the Extension; the agent cancels the request with an interrupt.
The key method runs on a thread of the agent's request executor (`zorka.req.threads`, `zorka.req.queue`), not on an
application thread, and many requests may run at the same time, so keep a key method thread safe.

### Keys of a Tripped Extension

When an Extension is tripped, all its keys answer `ZBX_NOTSUPPORTED` with the message `extension <id> tripped` until
reload or restart. The key `zorka.extensions[]` still answers and shows the status `tripped`.

## The JMX facade

`ctx.jmx()` returns a `Jmx`. Every method takes the name of an MBean server as its first argument; the platform MBean
server is `java`.

* `get(mbsName, objectName, path...)` reads a value from an MBean: the first element of the path is the attribute and
  the next ones lead into its value (keys, indexes, getters). It returns `null` when there is none. The object name
  may be a pattern.

* `rate(mbsName, objectName, pathNomDivHorizon...)` calculates a windowed rate of two associated attributes (such as
  execution time and number of calls): after an optional path to the statistics object, the numerator field, the
  divisor field and the time horizon, in seconds or `AVGn` for n minutes. It returns `null` while it cannot be
  calculated. The Module has to call it periodically to maintain the deltas it uses.

* `query(mbsName, query, attrs...)` starts a `JmxQuery` over the MBeans that match the pattern; `attrs` are the key
  properties of the object name to report for every match.

* `discovery(queries...)` builds a Zabbix low-level discovery document, in JSON, from queries;
  `discovery(mbsName, filter, attrs...)` builds one from the MBeans that match a pattern. An MBean with more key
  properties than the listed attributes is skipped.

* `registerStats(mbsName, beanName, attrName, desc, statDescriptions)` registers method call statistics as an MBean
  attribute; the processors `spy.zorkaStats` update them.

A `JmxQuery` is refined with its methods, each of which returns the refined query: `get(path...)` fetches an
attribute (and a path into its value) of every matching MBean, `listAs(regex, name)` lists the attributes of the
current object that match a mask or (after `~`) a regular expression, storing each under a name, and
`getValueAs(attr, name)` fetches an attribute and stores its value under a name.

The built-in `sql` Module uses all of this:

File `agent/zorka-instrument/src/main/java/com/jitlogic/zorka/instrument/sql/SqlModule.java`:

```java
    @ZabbixKey("sql.discovery")
    public String discovery(String attr, String tag) {
        return jmx.discovery(jmx.query(MBS, mbean, "name", "type").get(attr).listAs("**", tag));
    }

    @ZabbixKey("sql.avg5")
    public Double avg5(String attr, String tag) {
        return jmx.rate(MBS, mbean, attr, tag, "time", "calls", "AVG5");
    }
```

## Testing keys

`ExtensionTestKit.zabbix("sample.requests[]")` answers a request with the agent's own dispatcher: the same parsing,
conversion and `ZBX_NOTSUPPORTED` rules. See [Testing with zorka-ext-testkit](testing.md).
