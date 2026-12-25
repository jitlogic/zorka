# Zorka metrics in Micrometer: design

Status: **final**, accepted by the user on 2026-12-25. Zorka's metrics stand beside Spring's (way B of § 2). Micrometer's metrics in native outputs: **no-go** (§ 13).
Covers the metrics of the Embedded Agent: what the Agent hands over, what the Spring Adapter registers, and what happens where Zorka and
Spring measure the same. `zorka.adapter.` is the Reserved Prefix.

Points 1–16 are those of the Issue. "Run" marks what an experiment showed on real applications or in a small program; the others are read from
sources or jars. Versions: Boot 3.5.16, 4.0.11, 4.1.4, 4.2.1 with Micrometer 1.15.12, 1.16.10, 1.17.4, 1.18.1. Without a Boot line, a
statement holds for all four.

Decisions of the user (two review rounds, 2026-12-25):

| Subject | Decision | Where |
|---|---|---|
| Metrics both sides have | **B**: both, side by side; the modes `merge`, `zorka` and `spring` are dropped | § 2 |
| Equal names | Spring's or the application's meter wins, with one message; the same name means the same metric | point 8 |
| Switch | on/off, on by default | point 9 |
| Percentiles | `METRICS` without them; later as § 4 describes | § 4 |
| Absent label values | empty string | point 2 |
| Several contexts | every context gets all metrics | point 12 |
| Micrometer's metrics in native outputs | **no-go** | § 13 |

## 1. Overview

```
Agent (bootstrap loader)                          :  application's loader
                                                  :
Probes, JVM metrics -> MetricStore (live cells)   :
                          ^          |            :
        every 10 s: observers     compare series  :
                          |          |            :
                     MetricCollector-+--- rows ---:--> Spring Adapter --- function meters ---> MeterRegistry beans
                          |                       :      (gives way on equal names)              ^
                          v                       :                                             |
             native outputs (off by default)      :      Spring's producers, unchanged ---------+
                                                  :      the application's own meters ----------+
```

- The Agent counts as today. After each collector cycle it hands over rows for new and removed series; a row holds suppliers that
  read the live cell. No call crosses per request.
- The Adapter turns each row into a Micrometer function meter. Registries read them when they are scraped or push.
- **All** Zorka metrics are published under their OpenTelemetry names, beside Spring's meters. Nothing of Spring is switched off.
- Seven names are the same on both sides (more with OpenTelemetry conventions). There Spring's or the application's meter stays, and Zorka's
  leaves the registry.
- One switch, `zorka.adapter.metrics.enabled` (default `true`). `false` gives the registry as it is without the Agent.

No setting removes, replaces or wraps an observation, so Spans are never affected.

## 2. Zorka's metrics beside Spring's

Of Zorka's 124 metrics, 71 measure something Spring can measure too (§ 9): 7 under the same name, 64 under another one. The other 53 have no
counterpart. Three ways to deal with the 71:

- **A, naive under one name**: Zorka registers under Spring's names; Spring's meter takes over when it comes.
- **B, side by side**: Zorka registers under its OpenTelemetry names; both exist.
- **C, the baseline**: the first draft, with modes `merge`, `zorka` and `spring`, and a list of overlaps.

### What Micrometer does when two sides register the same name

"The later one overwrites the earlier one" does not exist in Micrometer (`MeterRegistry.getOrCreateMeter`, `registerMeterIfNecessary`). Run on all four lines:

| Second registration | Result |
|---|---|
| same name and tags, same type (both gauges) | the **first** meter stays and is returned; Zorka's value would hide Spring's for good |
| same name and tags, other type (Zorka's `FunctionTimer`, Spring's `Timer`; `FunctionCounter` and `Counter`) | `IllegalArgumentException` in the code that comes second, which can be Spring's or the application's |
| same name, other tag values | both exist; a sum over the name counts twice |
| same name, other tag keys | Prometheus registry: refused with a warning on 3.5 and 4.0, both exist on 4.1 and 4.2 |

So registration without any protection is not possible in A or B: with Zorka's metrics simply added, Boot's `process.uptime` met Zorka's equal id and
**the application did not start** (run on 4.2.1). Both ways need the same small **safety net**, and with it "Spring overwrites Zorka" does work:

- Before Zorka registers a metric, it looks whether the name is taken. If so, it does not register it.
- When someone else registers that name later, a `MeterFilter` removes Zorka's meters of the name first, and the new meter is created as if
  Zorka's had never been there.

This is one class, a `MeterFilter` with a listener. It was run on all four lines, in both orders. Point 8 has the details.

### A: one name for both

**How it works.** The Adapter translates Zorka's names, tags and units into Spring's: `http.server.request.duration{http.route=…}` becomes
`http.server.requests{uri=…}`. Zorka's meter is there until Spring's comes. Then Spring's stays, for the life of the context.

Tried with four metrics (HTTP server and client, Hikari maximum, Tomcat busy threads) on 3.5.16 and 4.2.1, with the net:

- `hikaricp.connections.max` switched from Zorka to Spring during start.
- `http.server.requests` and `http.client.requests` were always Spring's: its timer comes with the first request, Zorka's row up to 10 s later. For HTTP
  there is no visible race.
- `tomcat.threads.busy` stayed Zorka's, because Boot does not measure it by default.

Without the net (all four lines) `http.client.requests` had Spring's 5 calls and Zorka's 10 under one name, so a dashboard would have shown 15.

**The same name must be the same metric.** That is where the cost lies:

- 64 metrics need a mapping of name, tag keys, tag values and unit. Tag values have rules of their own (`uri="UNKNOWN"`, `outcome`, exception
  class names). One Zorka metric can be several of Spring's: `db.client.connection.count` is `.active` and `.idle` of three pool families.
- Spring's names and tags change per Boot line (`lettuce.command.completion` became `lettuce`), and applications change them with their own conventions.
- Some cannot be made equal: Zorka does not know the `uri` template of a client request; `executor.completed` is a gauge here and a counter there.
- The switch itself is harmless: a count that starts again looks like a restart to Prometheus' `rate`. But percentiles and maximum exist only after it.

**Pros.** One name per measurement. Dashboards made for Spring also show what Spring does not measure, such as Tomcat's threads.
**Cons.** The mapping and its upkeep per line; the same metric has two names in Zorka's native and Micrometer outputs; which side a number comes
from depends on the configuration and can only be seen in the log; the unit of switching is the name, so a client that only Zorka sees is lost, as in `merge`.

### B: both, under different names

**How it works.** Every Zorka metric is registered under its OpenTelemetry name. Spring's `http.server.requests` and Zorka's `http.server.request.duration`
are both there. The net matters only for the equal names; on those B behaves like A, without a mapping.

Run on all four lines with the real Agent: no meter of Spring's or the application's changed, was missing or was refused because of Zorka. Of
Zorka's metrics only the equal ones were absent (`jvm.memory.used`, `process.uptime`, four `executor.*`). With
`management.observations.conventions=open-telemetry` on 4.2.1 eight more names were equal, among them `http.server.request.duration`,
and all of them went to Spring.

| Series in Prometheus, test application of § 11 | 3.5.16 | 4.0.11 | 4.1.4 | 4.2.1 |
|---|---|---|---|---|
| without Zorka | 141 | 142 | 143 | 131 |
| C, `merge` | 165 | 166 | 167 | 158 |
| **B** | 210 | 211 | 211 | 202 |

**Pros.**
- Each name has one source and one meaning, always. Nothing depends on what Spring has switched on.
- Spring's meters keep their percentiles, histograms and dashboards.
- Nothing of Spring's internals is used. A new Boot line can bring a new equal name, and the net handles names nobody listed.
- The limits accepted for `merge` go away: a `RestClient` without Boot's builder and Redis pools have their Zorka metrics.
- Every context gets all metrics, without exceptions per context.

**Cons.**
- Overlapping measurements are there twice: about 45 more series than `merge` in the test application, over a quarter more. Users who pay per series notice.
- Two names for one event. The guide needs a table "Zorka's name, Spring's name" (§ 9) and the advice to use one of them in a dashboard.
- The two values may differ slightly, since they are measured at different places (0.343 s against 0.328 s in total for five requests in one run).

**To remove duplicates**, Boot's own property is enough, on either side (run on 3.5.16 and 4.2.1):

```properties
# Spring's off, Zorka's http.server.request.duration stays
management.metrics.enable.http.server.requests=false
# Zorka's off, Spring's hikaricp.connections.* stay
management.metrics.enable.db.client.connection.count=false
```

It works by name and prefix, so it also removes the application's own meters of that name, and for an equal name both sides.

### Comparison

| | A: one name | B: side by side | C: `merge`, `zorka`, `spring` |
|---|---|---|---|
| Duplicate measurements | none | yes, under two names | none |
| Settings | on/off | on/off, and Boot's `management.metrics.enable.*` | three modes |
| Knowledge about Spring in code | mapping of 64 metrics per line | none | Overlap List with conditions; producers per line; hook into `AutowireCandidateResolver` |
| What a missing entry does | wrong or missing tags; refused by Prometheus on 3.5, 4.0 | nothing | double or missing metric |
| Something only Zorka sees (client without builder) | lost | there, except under an equal name (point 8) | lost in `merge` |
| Upkeep per new Boot line | check the mapping | run the e2e suite | list, scan of each line's jars, hook check |
| Parts of `METRICS` (§ 12) | 5 | **3** | 6 |
| Complexity | medium to high, mostly data | **low** | high |

A and C know Spring's meters by name, B does not. That is the difference in cost.

**Decision: B.** It is the smallest, it cannot break a Spring dashboard, and it fits the rule "same name, same metric; calculated differently, both".
Its price is more series, and a user can cut them with a property Boot already has. A costs a mapping mainly to show Spring's names for things Spring was
not asked to measure. `merge` stays possible later: it is B plus conditions, and nothing in B has to be undone for it.

### Rejected: C

C had three modes: `merge` (Spring's metrics and what Spring does not report), `zorka` (Zorka's, with Spring's overlapping meters off) and `spring`. All were tried on the four
lines and worked. It is rejected for its cost. A list in the Adapter's jar had to name, per Boot line, each overlapping meter, its producer, and the condition under which it
exists. `zorka` had to give Spring's producers a filtered view of the registry through `AutowireCandidateResolver`, deep inside Spring: **its main risk**, since a change there
brings the meters back unnoticed. `merge` lost what Spring's meter covers only in part: clients without Boot's builder, Redis pools beside another pool. To add `merge` on top of B
later, the table of § 9 would become data and get those conditions; the hook would not be needed.

### Point 7: metrics both sides have

**Choice.** Both are published. There is no `merge`, no list in code and no condition at start. **Reason.** See the comparison.
**Rejected.** A and C.

### Point 8: equal names, and the application's own meters

**Choice.** No meter of Spring or the application is ever switched off, so their own meters survive by construction:

| Case | What happens |
|---|---|
| Unique name (`app.orders`) | nothing |
| Name of a Spring meter that overlaps with Zorka's (own `hikaricp.connections.idle{mine=yes}`) | nothing; Zorka's has another name |
| Own bean of a Micrometer class (`UptimeMetrics`, `JvmMemoryMetrics`) | its meters are there; Boot's bean backs off (`@ConditionalOnMissingBean`), and Zorka's equal names give way |
| Name of a Zorka metric | the application's stays, Zorka's leaves this registry. One message in the log names Zorka's metric, the other meter and the name they share, because the two can differ (below) |

Run on all four lines, the first three together. As without the Agent, Prometheus refuses Spring's `hikaricp.connections.idle{pool=…}` on 3.5 and 4.0,
because the application's own gauge of that name has other tag keys.

**The safety net** is one filter object per **leaf registry**, that is a registry that is not a composite. Zorka's meters are registered in the leaves only, never in a composite.

*How the filter gets there.* The Adapter has a `BeanPostProcessor` of its own. In `postProcessBeforeInitialization` it adds the filter to each `MeterRegistry` bean, and for a composite to the leaves
below it (`CompositeMeterRegistry.getRegistries`). So it stands before the customizers and filters that Boot adds in `postProcessAfterInitialization` (`MeterRegistryPostProcessor`), and before
any binder. Only classes of Spring Framework and Micrometer are used, so one build serves all lines. Two obvious ways do not work:

- A `MeterFilter` bean: Boot orders it among the others, and leaves it out for its own composite (`MeterRegistryPostProcessor.applyFilters` lets only
  `OnlyOnceLoggingDenyMeterFilter` through in 3.5, `MaximumAllowableTagsMeterFilter` in 4.x).
- `MeterRegistryCustomizer`: its package differs (`o.s.b.actuate.autoconfigure.metrics` in 3.5, `o.s.b.micrometer.metrics.autoconfigure` in 4.x).

*Why leaves.* Every registration ends in a leaf, whether it comes through Boot's composite, directly, or through the static `Metrics`. In a composite the net has a hole: the composite's filter
strips the row tag (below), so its children hold Zorka's meter under the plain id, and a registration directly in a child throws. `/actuator/metrics` descends into composites
(`MetricsEndpoint.collectNames`) and shows Zorka's meters. Code that searches an injected composite with `find` does not see them.

*What it does.*

- *Which names are equal.* Each meter has keys per registry: its Micrometer name, and the name the registry shows,
  `registry.config().namingConvention().name(name, type, baseUnit)` without a final `_total`; timers, long task timers and summaries
  also the shown name with `_count`, `_sum` and `_max`. Two meters are equal when they share a key. All are needed:
  - The shown name finds what is equal only after conversion. Prometheus turns `.` into `_` and appends `_total` to counters and the unit to timers and gauges, so Zorka's counter
    `cache.requests` meets the application's `cache.requests.total`, and Zorka's timer `spring.tx.completion.duration` the application's `spring.tx.completion.duration.seconds`.
    Such pairs are refused on **all four** Micrometer versions; that 1.17 and 1.18 accept other tag keys (point 2) holds within one Micrometer name only.
  - The Micrometer name finds the same metric with another unit or type (`executor.active` with and without the unit `threads`, `jvm.cpu.time` in ns and in seconds).
  - `_total` is cut because Prometheus refuses a gauge or timer beside a counter whose name differs only by it.
  - A gauge of others **without a base unit** has one key more: the name shown with the unit `seconds`. It may be a `TimeGauge`: Micrometer sets its unit only after the filters
    (`MeterRegistry.newTimeGauge`), so `map` cannot see it. The registry's own time unit is not public (`getBaseTimeUnit` is protected); Prometheus, whose names carry the unit, uses seconds.
  - The three endings are the parts under which Prometheus shows a timer or summary. A gauge with the name of a part is refused on 1.18 (`_count`, `_sum`). With `_max` it is worse on 1.15 and 1.16: the **whole
    scrape** fails with an `IllegalStateException` (run: Zorka's gauge `a.b.max`, the application's summary `a.b`; the kind of name `executor.pool.max` and `db.client.connection.max` are).
- *Zorka registers a meter,* one at a time per registry: it marks the keys as "being created" and looks whether one is remembered as somebody else's. If not, it registers and notes the meter under the keys of
  the name it asked for and of the id it got, since a filter may rename. Then it looks again, now with all these keys, and removes the meter if one is somebody else's. Last it clears the mark.
- *Whose id is it?* The first `map` on the registering thread is Zorka's, every other one is for an id of others, also on that thread (listeners). Zorka's ids carry an extra tag with the row's number, which
  `map` strips: `MeterRegistry.getOrCreateMeter` first looks up the unfiltered id (`preFilterIdToMeterMap`) and skips all filters when it knows it. The tag does not tell whose id it is, because a filter
  before the net may drop it.
- *Is the returned meter new?* The net's own `onMeterAdded` listener says so. A meter that is not new is never kept, or the next remove row would take away somebody else's. It counts as an equal name only
  if one of its keys is somebody else's; an `IllegalArgumentException` always does. In a closed registry, for a meter the application denies, and for a second row that a filter of the application made
  equal to Zorka's first (point 5), nothing else happens.
- *`map(id)`, for ids of others:* remembers the keys, waits while one is marked as being created, then removes Zorka's meters with one of them. If another thread is already removing such a meter, it waits
  until the meter has left the registry. Names present before the filter are remembered when it is added. A name, type and unit already seen returns at once, with one lookup in a concurrent set and
  no lock (§ 6 says why this matters). It is entered there only **after** the removal.
- *A wait ends after 2 s per registration,* and `map` then goes on as if there were none. A thread never waits for itself. Normally a wait lasts microseconds. It needs an end because removing needs the
  registry's lock, and `onMeterAdded` listeners run under that lock: a listener that registers an equal name would block two threads for good (run). For the same reason a lock of our own around
  the registration is not possible. The end is long because a pause of the other thread (garbage collection, CPU limit of a container) or a slow listener can take hundreds of milliseconds.
  Run, 300 000 names registered by two threads at once: without the wait up to a fifth of the application's registrations threw, with it none.
- It is decided per registry and name, and stays decided until the context closes.

Run on the four Micrometer versions, with a Prometheus and a simple registry, a composite over both and all three in the global registry, Zorka's gauge `jvm.class.count` in both leaves:

| The application registers the name as | Result |
|---|---|
| counter or timer through the composite | its meter in both leaves, Zorka's gone |
| counter or gauge directly in one leaf | its meter there; the other leaf keeps Zorka's |
| counter or gauge through `Metrics` | its meter in both leaves, Zorka's gone |
| counter with other tags in one leaf | its meter there, Zorka's gone |

Names that become equal in Prometheus, with Zorka's meter first and the application's first, on the same four versions. The application's meter has other tag
keys. "Refused" means that only Zorka's series are scraped when Zorka's comes first:

| Zorka's | The application's | Without the net | With it |
|---|---|---|---|
| counter `cache.requests` | counter or gauge `cache.requests.total`; counter `cache.requests_total`, `cache-requests` | application's refused | application's stays, Zorka's gone |
| timer `spring.tx.completion.duration` | timer, counter, gauge, summary or long task timer `spring.tx.completion.duration.seconds` | refused | stays, Zorka's gone |
| gauge `jvm.memory.used` in bytes | gauge `jvm.memory.used.bytes` | refused | stays, Zorka's gone |
| counter `jvm.cpu.time` in seconds | counter `jvm.cpu.time.seconds.total` | refused | stays, Zorka's gone |
| timer `db.client.connection.wait_time`, gauge `….pending_requests` | `….wait.time`, `….pending.requests` | refused | stays, Zorka's gone |
| gauges in seconds `process.uptime`, `job.last_success.time`; timer `db.client.connection.wait_time` | `TimeGauge` `process_uptime`, `process.uptime.seconds`, `job.last.success.time`; `db.client.connection.wait.time` | refused | stays, Zorka's gone |
| timer `spring.tx.completion.duration` | gauge `spring.tx.completion.duration.seconds.count`, `.sum` | refused on 1.18, both stay on the others | stays, Zorka's gone |
| gauge `db.client.connection.count` | summary `db.client.connection` | refused on 1.18, both stay on the others | stays, Zorka's gone |
| gauge `a.b.max` (made up) | summary `a.b` | scrape fails on 1.15 and 1.16, both stay on the others | stays, Zorka's gone |
| gauge `executor.active`; counter `jvm.cpu.time` in seconds | the same names in `threads`; in ns | both stay, in two units | stays, Zorka's gone |

- Race, 60 000 pairs that are equal only in Prometheus and 200 000 with equal names, two threads of the application against Zorka's: nothing thrown, refused or left over. The same for two threads that
  register `t.seconds.count` and `t.seconds.sum` beside Zorka's timer `t`, 40 000 registrations.
- A filter that answers `ACCEPT` before the net (`acceptNameStartsWith("jvm.")`, also with `deny()` behind it), `jvm.class.count` in both orders, with the same and with other tags: the application's meter
  stays, Zorka's goes, also through a composite. This is why the net does not use `MeterFilter.accept`, which Micrometer skips then. The remove row works too.
- A filter that drops tags, also the row tag, before or after the net: no wait, no false message. A filter that renames Zorka's metric to a name of the application, or both, before or after the net, one
  after the other in both orders: the application's meter stays, Zorka's goes.
- Zorka's registration, or the listener inside it, held for 30, 300 and 1500 ms: correct. Held for 2.5 s: an `IllegalArgumentException` in the application is possible.
- An `OtlpMeterRegistry` leaves names as they are, so there `cache.requests` and `cache.requests.total` both stay, rightly.
- The application of § 11 on all four lines, with `PrometheusMeterRegistry`, `OtlpMeterRegistry` and Boot's composite, and the cases of the first table: no registration threw, and no metric of Zorka's gave
  way by accident.

**What an equal name costs.** The whole metric leaves the registry, also series that Spring does not have. Boot measures only `ThreadPoolTaskExecutor` and `ThreadPoolTaskScheduler` beans
(`TaskExecutorMetricsAutoConfiguration`), Zorka every one that is initialized. So executors that are not beans have no `executor.active`, `.completed`, `.pool.size` and `.pool.max`;
their `executor.queue` and `executor.rejected` stay.

`METRICS/acceptance.md` needs this exception to "every Zorka metric with data is present".

**Reason.** An exception in the application's code or a refused meter of the application must not come from adding the Agent. An equal
**Micrometer** name has the same meaning on both sides, so little is lost. Where only the shown names are equal, the metrics can differ, and Zorka's gives way only so that the application's is not refused.

**Rejected.**
- Both under one name: refused on 3.5 and 4.0, an exception with equal tags.
- A prefix (`zorka.process.uptime`) for the equal names: a metric with two names in Zorka, and a duplicate without information.
- Zorka wins: it would need the hook of C.
- One rule per id instead of per name: calls counted twice under one name, see A.
- Binding to the composite through a `MeterBinder` bean: the hole described above.
- Comparing names after cutting `total` and the unit ourselves: a copy of Prometheus' rules (units, order, characters, `_info` and `_created`, which it cuts too) that would have to follow each
  Micrometer version, and wrong for registries with other rules. The convention is what the registry itself uses, and an application may replace it.

**Limits.** The net does not see:

- a filter of the application that renames another meter **to** the name of a Zorka metric, as it runs after ours;
- a naming convention set after Zorka's meters were registered: their keys are those of the old one;
- registrations of equal names at the same moment when the wait of 2 s runs out: Zorka's thread is held up that long, a listener is that slow, or a listener registers an equal name under the
  registry's lock (none known in Boot; inside Zorka's own registration also without a wait). An exception, or a refused or removed meter of the application, is then possible;
- a filter that renames Zorka's metric, and a first registration of the new name at the same moment: the mark covers only the name Zorka asked for, and `map` cannot know what a later filter does. An
  exception or a refused meter of the application is possible;
- two metrics of Zorka's that a filter of the application renames to one name, when their types differ: the second is missing, and the message wrongly speaks of another meter;
- the other endings Prometheus may add, such as `_active_count` of long task timers in older formats. No such clash was found with a gauge `a.b.seconds.active.count` beside a long task timer (run).

A net this careful gives way without need in some places: beside a plain gauge without a unit (`process_uptime`), on versions that accept a name equal to a part, and in a registry whose convention writes `_` for `.` but has no
`_total` rule (`SimpleMeterRegistry`: `cache.requests` beside `cache.requests.total`). Then Zorka's metric is missing there, never the application's.

### Point 9: off

**Choice.** With `zorka.adapter.metrics.enabled=false` the Adapter subscribes to nothing, registers nothing and adds no filter. Native outputs of the Agent, if the user has any,
keep their metrics. **Reason.** The way back to an unchanged application. Run: the meter names equal those without the Agent
(4.2.1; on 3.5.16 all but `jvm.gc.concurrent.phase.time`, which exists only after a concurrent collection). **Rejected.** A mode property with two
values: more to explain than on/off. The setting for traces is `DESIGN-TRACING`'s and independent of this one.

## 3. Zorka's metrics as meters

### Point 1: meter types

**Choice.**

| Kind | Meter | Value |
|---|---|---|
| `CALL` | `FunctionTimer` | count and total time of the cell |
| `COUNTER` | `FunctionCounter` | total of the cell |
| `GAUGE` | `Gauge` with a strong reference | value of the cell |

- Step registries make the differences themselves. The first interval holds everything since the metric began, as with Spring's
  own function meters.
- Series fed by `record` or `add` only grow. Series fed by totals (`setTotals`, `setTotal`: garbage collectors, class loading, CPU time, pools) fall when their source starts again. Run: a step registry
  (`StepFunctionCounter`, `StepFunctionTimer`) then sends a **negative** interval, also over OTLP. So **for these series only** the supplier never goes back: when the source falls, it adds the last value as an offset.
  Reading, comparing and adding are one step under a lock of the supplier, because several registries read at the same time; with atomics alone a late reader looks like a
  falling source and the total is added again. Run with the lock: four readers, five falls, the total exact and never lower than before. The offset is in the
  row's supplier, not in the cell, so native outputs do not change.
- Interval maximum and peak in flight are not published.

**Reason.** Function meters take cumulative values and need no call per request. Maximum and peak are values of the Agent's 10 s window;
a scrape every 60 s would miss five of six, and a new name for them would be a new metric.

**Rejected.** `Timer` fed by the Agent (point 11). `Meter` with free measurements (`newMeter`): registries show it as untyped values.
A `Gauge` named `….max` like Spring's timers: Spring's maximum decays over the registry's own step, Zorka's would not.

**Known differences.** In OTLP a `FunctionTimer` is a histogram without bounds, minimum or maximum (`OtlpMetricConverter.writeFunctionTimer`). Micrometer 1.18 sends one bucket count,
earlier versions none (run). OTLP sends all timers in milliseconds, Spring's too (`OtlpConfig.baseTimeUnit`, used by `OtlpMeterRegistry.getBaseTimeUnit`); `Gauge` keeps the unit it declares.

### Point 2: names, units, tags

**Choice.**
- Name: the OpenTelemetry name, unchanged.
- Base unit from UCUM: `{…}` → none, `By` → `bytes`, `s` → `seconds`, `d` → `days`, `1` → `ratio` on a gauge and none elsewhere. Run: all 124
  names come out of `PrometheusMeterRegistry` as `MetricNames` writes them for the native output, on all four lines.
- Tags: every series of a metric has **all** label keys, call metrics also `error.type`. An absent value is `""`.
- Overflow series: the same keys, each with the value `_overflow_`.
- `agent.attrs` are not added. Common tags come from `management.metrics.tags` (Boot's `PropertiesMeterFilter`), as for every other meter.

**Reason.** `PrometheusMeterRegistry` (`applyToCollector`) of Micrometer 1.15 and 1.16 (Boot 3.5, 4.0) refuses a meter whose tag keys differ from an earlier one of
the same name; 1.17 and 1.18 accept it (run). Two Micrometer names that become one Prometheus name are refused on all four (point 8). Prometheus treats `label=""` as an absent label, so queries written for the native
output give the same result. OTLP sends the attribute with an empty string.

**Rejected.** `none` as Spring uses it: a query `error_type!=""` would count successful calls. Leaving the key out: refused on two lines.
The key `otel.metric.overflow` for the overflow series: an additional key, refused as well. Names in Spring's style: the same metric
would have two names in native and Micrometer outputs (alternative A, § 2).

### Point 3: series that come and go

**Choice.** No listener for new series. After each collector cycle the Agent compares the store with what the subscriber already has and
hands over added and removed rows. A new subscriber gets the full set at once.
- A new series is late by at most `metrics.interval` (10 s). Its count is not lost, since values are cumulative.
- A removed gauge series, and all series of a metric whose Module stops, are removed from the registry in the same way.
- The Adapter holds the rows, and so the suppliers and cells, strongly until they are removed. Function meters hold their source weakly
  (`CumulativeFunctionTimer`, `StepFunctionTimer`; the gauge is made with a strong reference).

**Reason.** `StoredMetric.create` runs on request threads and knows no listener today. A comparison per cycle costs one walk that the
collector does anyway for native outputs.

**Rejected.** A listener on new series: foreign code on a request thread, inside the creation of a cell. Comparing on a scrape: only
Prometheus has one, and it would run the walk on a request thread. A shorter interval: an application that needs it can set it.

### Point 4: freshness

**Choice.** Only the collector runs observers. Counts and times of calls are live at each scrape; observed values (JVM, pools, executors)
are at most one interval old. **Reason.** The cycle also closes the interval of the native values, so there can be only one. Observers may
take locks of pools; a scrape should not wait for them. **Rejected.** Running observers per scrape: several registries would run them
several times, and step registries read each meter on its own, so they would run once per meter.

### Point 5: cardinality

**Choice.** `metrics.series.max` (1000 per metric) stays the limit. `MeterFilter` beans of the application and Boot's
`management.metrics.*` filter (`PropertiesMeterFilter`) apply on top, as for any meter. Boot's `max-uri-tags` filters (`OnlyOnceLoggingDenyMeterFilter` in 3.5,
`MaximumAllowableTagsMeterFilter` in 4.x, made by the HTTP auto-configurations) do nothing, as they look at Spring's names.

**Reason.** The labels of declared metrics are bounded by design (no raw URLs, SQL or ids), and overflow keeps the total right.

**Rejected.** A second limit in the Adapter: two limits with two overflow rules.

**Limit for the guide.** A filter that **drops a tag** (`MeterFilter.ignoreTags`) makes several series equal. Function meters cannot be
merged: the first stays, the others are lost with one warning (`MeterRegistry.checkAndWarnAboutDoubleRegistration`; run). Filters that rename, add or deny are fine.

### Point 15: annotations and Extensions

**Choice.** Metrics declared by Zorka's `@Timed`, `@Counter`, `@Gauge` and by Extension Modules are published like
built-in ones. If their name equals another meter's, the other meter wins, as in point 8.
**Reason.** The application asked for them, and nothing else reports them. **Rejected.** An own switch: Boot's
`management.metrics.enable.*` takes their names too.

## 4. Percentiles

### Point 11

**Choice.** Zorka's meters start without percentiles, histogram buckets or SLO counts. **`006-LATENCY-HISTOGRAMS` is not a prerequisite** of `METRICS`.

**Reason.** With B, Spring's timers stay and keep all of `management.metrics.distribution.*`. Of Zorka's 34 call metrics, 18 have such a counterpart, at
least in part. What nobody has percentiles for:

- `db.client.operation.duration` for JDBC, the most useful of them, and R2DBC without `r2dbc-proxy`;
- `spring.tx.completion.duration`, `hibernate.flush.duration`, `mybatis.statement.duration`;
- HTTP clients without Boot's builder, `soap.server.request.duration`, `mail.client.operation.duration`, `job.schedule.delay` and the other call metrics
  without a counterpart (§ 9).

**Rejected.** The four other ways below, for the first version.

### What percentiles would cost

Micrometer has no function meter with buckets: `HistogramSupport` belongs to `Timer`, `DistributionSummary` and `LongTaskTimer` only, and `MeterRegistry` has
no `new…` method that takes bucket counts (micrometer-core 1.15.12–1.18.1). So buckets of the Agent cannot be handed over as such. Four ways remain:

| Way | On the request thread | Result | Complexity |
|---|---|---|---|
| P1: each call is also recorded into a Micrometer `Timer` | Bridge call and `Timer.record`, about 175 ns, per context | exact, all of Boot's settings. Calls before the series is known (up to 10 s) are missing | low to medium |
| **P2: buckets in the Agent, replayed into a `Timer` after each cycle** | 11–16 ns more in the cell | all of Boot's settings; as exact as the buckets; count and sum exact | medium |
| P3: one counter per bucket with a tag `le` | as P2 | wrong type; Prometheus names it `…_total`; no percentiles in other registries | low |
| P4: percentiles computed by the Agent, as gauges | as P2 | cannot be summed over instances; new names | low |

Costs are absolute values of one thread without contention in a small program, not a verdict on overhead; a measurement with simulated work belongs to the implementation.

**How P2 works.** `CallCell` counts calls and time per bucket. After each cycle the Agent hands over the differences of each changed series, and the Adapter records
the mean of each bucket as often as the bucket had calls. The Adapter registers a `Timer` instead of a `FunctionTimer`, so `percentiles`,
`percentiles-histogram`, `slo` and the maximum work as for Spring's timers, in every registry.

Run on all four lines, 100 000 calls, log-normal around 8 ms, percentiles in ms:

| | p50 | p95 | p99 | count, sum |
|---|---|---|---|---|
| exact | 8.0 | 25.4 | 41.3 | |
| `Timer` fed directly | 8.1 | 26.2 | 41.9 | exact |
| P2 with 81 buckets (4 per power of two, 65 µs to 60 s) | 7.9 | 27.3 | 37.7 | exact |
| P2 with the 15 buckets of OpenTelemetry's default | 7.2 | 32.4 | 32.4 | exact |

The replay took 17 ms for these 100 000 calls, on the Agent's scheduler thread; that is 10 s of an application with 10 000 calls per second. Prometheus showed a
real histogram with 69 `_bucket` lines per series.

**What it needs.**

| Part | Change |
|---|---|
| zorka-core | buckets in `CallCell` for chosen metrics (`bounds()` and `bucket(i)` exist, with one bucket today; `MetricCollector` already exports them); differences per subscriber |
| Bridge | one more row operation: id, `long[]` counts, `long[]` sums; the bounds in the `add` row |
| Adapter | `Timer` and replay for these rows |
| Property | `zorka.adapter.metrics.histogram`, a list of names or prefixes, for example `db.client.operation.duration,spring.tx`; empty by default |
| Memory | computed: about 1 kB per series with 15 buckets, 6 kB with 81; so only for chosen metrics |

- **Effort:** two Issues for the function, and the usual pair for measuring overhead. The first (buckets in the Agent, with the layout) is what `006-LATENCY-HISTOGRAMS`
  is about, and it also gives the Standalone Agent histograms in its Prometheus output. The second (Bridge, replay, property, tests) is new.
- **Limits:** counts of these metrics are up to 10 s old instead of live. `jvm.gc.duration` and `db.client.connection.wait_time` of pools that report totals cannot have buckets
  (`setTotals`). A context that starts later begins at zero.
- P1 is less work, but runs Micrometer's code and the application's filters inside the Probe, once per context, and gives the Standalone Agent nothing.

**Decision.** `METRICS` is built without percentiles. Afterwards narrow `006-LATENCY-HISTOGRAMS` to "buckets in `CallCell`" and let the Adapter's part follow it as an Issue
of its own. Nothing in this design has to change for it: the row and the Bridge can be extended (§ 7).

## 5. Registries and contexts

### Point 12: several registries, contexts, restarts

**Choice.** The Adapter publishes to every **leaf registry** of the context, once: each `MeterRegistry` bean that is not a composite, and each non-composite registry below a composite bean. It
starts when all singletons exist (`SmartInitializingSingleton`); a registry bean created later gets the metrics when it is created.

| Case | What happens |
|---|---|
| One registry | gets the metrics |
| Several registries | each gets every metric once; Boot's composite gets nothing itself |
| Composite defined by the application, its registries not beans | the registries below it get the metrics. The filter may come after their first meters; Micrometer then logs its warning about a late filter (`MeterRegistry.Config`), and the net works all the same (run). Boot applies `management.metrics.*` to the composite only, so it has no effect on Zorka's meters there |
| Composite defined by the application, and a registry bean beside it | both get the metrics. Boot's own binders skip the one beside it: with only user-defined composites, `MeterRegistryPostProcessor.isBindable` accepts composites only. Run on all four lines: a `PrometheusMeterRegistry` beside the composite had Zorka's metrics and no `jvm.threads.live` |
| Registry that is no bean, added to a composite after the start | gets nothing from Zorka; Boot's meters reach it, because a composite passes its meters on to a new child (`CompositeMeterRegistry.add`, `updateDescendants`) |
| Global registry | Boot adds its registries to it (`management.metrics.use-global-registry`); nothing is registered there directly, so nothing is counted twice |
| Several contexts in one JVM | **every** context with a registry gets **all** metrics of the JVM, as with Boot's JVM binders. Equal names are decided per registry |
| One registry visible in two contexts | served once, by the first |
| Management context on its own port | a child (`ChildManagementContextInitializer`) without a registry bean of its own; the parent's holds the metrics, and both ports' Tomcat connectors appear in it (run) |
| Closed context | see below |
| DevTools restart | the old context is closed, the new one subscribes; values continue, because the Agent stays |

**Closing.** Boot closes the registries on `ContextClosedEvent` (`MeterRegistryCloser`; in 3.5 inside `MetricsAutoConfiguration`, a class of its own in 4.x), before any bean is destroyed:

1. `close` of a push registry sends its last interval. Zorka's meters are still there and are part of it (run with a `StepMeterRegistry`).
2. Until the beans are destroyed the Agent may still hand over rows. In a closed registry a new meter is a no-op and is not stored (`MeterRegistry.getOrCreateMeter` checks `isClosed`), and removing works (run).
3. `destroy` of the Adapter sets "closed", ends the subscription and then removes Zorka's meters, also from closed registries, so that a registry someone still holds keeps nothing of the Agent. Run on all four
   lines: the registries were closed when `destroy` ran, and no `db.client.*` or `spring.tx.*` meter of Zorka's was left.

The Agent may be handing over rows at that moment. So the consumer and the removal in `destroy` share one lock of the Adapter per subscription, and the consumer looks at "closed" before each row and drops the
rest. `destroy` then waits for one row at most. Run on the four Micrometer versions, 6000 times each with `destroy` during a call: without the lock `destroy` failed with a `ConcurrentModificationException` or left
meters behind in more than half of the runs, with it never.

Run on 3.5.16 and 4.2.1: two contexts, first closed, second continues; management port; four restarts with a new class loader each. No meter twice, the number of subscriptions returned to its start
value. Each restart left about ten series more: those of the old connection pool, database name, executor and connector, which stayed in the Agent's store. `metrics.series.max` bounds them.
Heap dumps: the metric store and its subscriptions hold no object of a closed context. **Something else in the Agent does:** a thread started on demand (`RealSpyRetransformer`'s executor) inherits
the context class loader of the application thread that started it. That belongs to `DESIGN-AGENT` (context class loader of Agent threads).
In the test application H2, Spring Data and a shutdown hook also held it, without the Agent too, so collection of the
whole loader was not seen; `METRICS` has to test it with an application without them.

**Reason.** Every registry the application reads from should show the metrics, and the safety net works in leaves only (point 8). The result equals Boot's for one or several
registry beans. It differs in two cases with a composite: a registry bean beside a user-defined composite gets Zorka's metrics and not Boot's, and a registry added to a composite after the
start gets Boot's and not Zorka's. The second is a limit for the guide: Micrometer has no public hook for "child added".

**Rejected.** A `MeterBinder` bean, bound by Boot's rules: it binds composites (point 8). One publishing context per JVM: which one would depend on the start order, and closing it would stop the metrics.
Publishing to `Metrics.globalRegistry`: applications that switch it off would get nothing. Filtering metrics by context: the store does not know contexts.

### Point 13: without Micrometer or without Boot's integration

**Choice.** The Adapter's metrics part is created only when `MeterRegistry` is on the class path (`@ConditionalOnClass`). Its `BeanPostProcessor` acts on registry beans, so without one nothing is
subscribed, and no order against Boot's auto-configurations is needed. Then the Agent has no subscriber and does no metric work beyond its cells.
One message at `debug`, none at `info`. `SimpleMeterRegistry` (`SimpleMetricsExportAutoConfiguration`) is a registry like any other: `/actuator/metrics` shows Zorka's metrics.
**Reason.** An application without Micrometer did nothing wrong. **Rejected.** A warning; a registry made by the Adapter.

### Point 14: what is on

**Choice.**

| Thing | Rule |
|---|---|
| Declared metrics of Modules | always counted, as today |
| JVM metrics | declared when a native output **or** a subscriber exists |
| Collector cycle | as today: runs while metrics exist |
| Collector's export, `zorka_stats` scanner | only with a native output. `zorka_stats` is not published to Micrometer |
| `metrics.interval`, `metrics.delay`, `metrics.series.max` | apply |
| `metrics.filter.*`, `metrics.attr.*` | native outputs only |
| `management.metrics.enable.*`, `management.metrics.tags`, `MeterFilter` beans | apply to Zorka's meters by their names (`management.metrics.enable.spring.tx=false`) |

**Reason.** The `filter` and `attr` settings work on the exported samples, which do not exist here, and the application already has Boot's
settings for the same purpose. `zorka_stats` is not in the store, and no built-in Module calls `zorkaStats` any more.

**Rejected.** Applying `metrics.filter.*` in the Adapter: two filter languages on one meter. Creating `MetricsModule` with a dummy output:
it would export records nobody reads.

## 6. Cost

### Point 16

**Choice.** Nothing is added to the request path, with two exceptions. The first registration of a meter passes the net once. And a lookup of a meter that a filter **denies**, for example Spring's `http.server.requests` switched off as in § 2, passes it every time: Micrometer does not store
denied ids (`MeterRegistry.getOrCreateMeter`), so every such lookup runs all filters, ours too. Therefore `map` must stay cheap and take no lock for a known name. All periodic work is on the Agent's scheduler thread.

| Work | Thread | How often |
|---|---|---|
| Counting into cells | request thread | per call, as in the Standalone Agent |
| Observers (JVM, pools) | Agent scheduler | per interval, as today |
| Comparison: one walk over all series with a lookup by identity | Agent scheduler | per interval and subscriber, that is per leaf registry |
| Creating or removing a meter | Agent scheduler | once per series |
| Reading a value: one supplier, one or two atomic reads; for series fed by totals also a short lock | registry's thread | per meter and scrape or push |
| Filter that watches for equal names, accepted meter: one lookup of name, type and unit; for a new name also its keys (two; three for a gauge without a unit; five for a timer or summary) | thread that registers a meter for the first time, often a request thread | once per new id and leaf registry. It waits if Zorka registers or removes an equal name at that moment: microseconds, at most 2 s |
| The same filter, denied meter: one lookup of name, type and unit, no lock (run: 1000 lookups, 1000 calls of `map`; accepted 1) | thread that looks the meter up, often a request thread | per lookup and leaf registry |
| Spring's own meters | as without the Agent | unchanged; what both measure is recorded by both |

The worst case for the walk is 124 metrics with 1000 series each. The comparison uses the cells directly, without the sorted copy
that `series()` makes, and allocates only for changed rows. A scrape at the limit costs what the same number of Spring's meters
costs. **Reason.** The per-request budget belongs to the Probes. **Rejected.** Handing over all values per cycle: a copy of every
value every 10 s, and stale counts between cycles.

B makes scrapes and pushes larger: 28.5 kB instead of 18.4 kB per scrape in the test application on 4.2.1.

One effect to know: registries that push over HTTP are themselves HTTP clients. Their requests appear in
`http.client.request.duration` (run: `POST` to the OTLP endpoint).

## 7. Needs from the Bridge

| What crosses | Direction | Thread | Rate | Lifetime |
|---|---|---|---|---|
| `subscribe` | Adapter → Agent | thread that starts the context | once per leaf registry and context | until its `Runnable` runs |
| rows, first set | Agent → Adapter | caller of `subscribe`, before it returns | once | – |
| rows, changes | Agent → Adapter | Agent scheduler, one call at a time | at most once per interval, only with changes | – |
| suppliers in a row | Adapter → Agent | any registry thread, many at once | per scrape or push | from the `add` row to its `remove` row; later reads give the last value |
| end (`Runnable`) | Adapter → Agent | thread that closes the context | once; further calls do nothing. It returns at once; a call that is running may still end afterwards (`spring-embed-agent.md` § Bridge) | – |

```java
/** Agent side, reached through the Bridge. */
Runnable subscribe(Consumer<List<Object[]>> rows);

// a row, by index:
//  0 Integer          operation: 0 add, 1 remove (then only id follows)
//  1 Long             id, unique in the JVM, never used again
//  2 String           kind: "call", "counter", "gauge"
//  3 String           OpenTelemetry name
//  4 String           UCUM unit
//  5 String[]         label keys, "error.type" last for "call"
//  6 String[]         label values, same length, "" for absent, "_overflow_" in the overflow series
//  7 LongSupplier     count ("call"), else null
//  8 DoubleSupplier   sum in seconds ("call"), else the value
```

- **Order:** within one call all remove rows come before the add rows. A series that was replaced between two cycles comes as a remove and an add with the same name and labels; in the other
  order the add would return the existing meter and the remove would take it away, and the series would be missing for good (run).
- Late subscription works: beans exist only after the Agent has started.
- An exception of the consumer is caught, logged once and does not stop the cycle or other subscribers. Suppliers do not throw.
- `subscribe` must not run while the store's lock is held, and the Agent calls the consumer without holding it.
- The Agent holds the consumer strongly until the end `Runnable` runs, so the Adapter must run it when the context closes or fails to start.
- **A call may still run when the Adapter ends the subscription,** so the Adapter protects itself (point 12, "Closing"). Neither side holds the store's lock while it calls the other or waits.
- A supplier refers to a cell of the Agent and to nothing of the application.
- A further operation or element can be added at the end of a row; the Adapter ignores what it does not know.

## 8. Changes in the Agent

| Class | Change | Why it cannot be avoided |
|---|---|---|
| zorka-core `MetricStore` | hands out subscriptions: keeps per subscriber what was sent, compares after a cycle, calls the consumer with remove rows first | nothing reports new series today, and the cells are not visible outside the package |
| zorka-core `StoredMetric` | a walk over the series without the sorted copy | `series()` copies and sorts for the exporters |
| zorka-core `CallCell`, `CounterCell` | tell whether they are fed by totals; for those a supplier with lock and offset wraps them | step registries send negative values otherwise |
| zorka-core `MetricCollector` | after `rollInterval`, runs the comparison of each subscriber | the comparison must see the values and series of this cycle. When the last metric goes, `metricRemoved` cancels the task: with a subscriber it schedules one more run first, else the last removals would never be handed over. It runs under the store's lock, so it cannot compare itself |
| zorka-core `AgentInstance` | gives the Bridge access to the subscription | the mechanism is `DESIGN-AGENT`'s |
| zorka-instrument `MetricsModule` | splits: JVM metrics when a native output or a subscriber exists; export, scanner and outputs as today | embedded there is no native output, so no JVM metrics |
| zorka-instrument `InitModule` | requires `MetricsModule` also for a subscriber | today it does so only for a native output. Run: `metrics = yes` alone does not create the Module |

A subscriber comes after the Agent has started, so the Embedded Agent declares the JVM metrics at start unless
`zorka.adapter.metrics.enabled` is `false`.

The Standalone Agent has no subscriber: no comparison runs, and its metrics, names, outputs and Zabbix keys stay as they are.

## 9. Which metrics overlap

### Point 6: definition and format

**Choice.** Two metrics overlap when they measure the **same event or the same state**, whatever they are called. If Spring's meter covers
only part of what Zorka's does, or the other way round, they do not overlap: both stay. The list has a row for all 124 declared
metrics (the golden files in `agent/zorka-instrument/src/test/resources/modules`), those without a counterpart too.

**Reason.** Names say little: `jvm.gc.pause` and `jvm.gc.duration` are the same event, and `cache.puts` is only a part of
`cache.operations`. **Rejected.** A list of overlapping metrics only: the completeness test could not tell "no overlap" from "forgotten".

This is a **table for the guide**, not data in the Adapter.

How to read the tables:

- **Producer**: where Spring's meter comes from, for an observation with its context class. Auto-configuration classes of Boot unless named otherwise. 3.5 has them in `spring-boot-actuator-autoconfigure`,
  `org.springframework.boot.actuate.autoconfigure.{metrics,observation,r2dbc,scheduling,ssl}`; 4.x in one module per technology with the package
  `org.springframework.boot.<technology>.autoconfigure.{metrics,observation}`. JVM, system, logging, startup, executors and TLS are in
  `spring-boot-micrometer-metrics`. The RabbitMQ classes are in `spring-boot-amqp` in 4.0 and 4.1, in `spring-boot-rabbitmq` in 4.2.
- **Boot**: lines where Spring's meter exists. Meter names come from the class files of each line's jars.
- **Equal name**: **yes** in Micrometer without any setting; *conv* with OpenTelemetry conventions: `management.observations.conventions=open-telemetry` in
  4.2, or convention beans of the application (JVM from 4.1, HTTP server from 4.0).
- A row with `{label=value}` covers only the series with that value; the metric's other series have no counterpart.

### HTTP

| Zorka metric | Kind | Spring's meter(s) | Producer | Boot | Equal name |
|---|---|---|---|---|---|
| `http.server.request.duration` | call | `http.server.requests` | `WebMvc-`, `WebFluxObservationAutoConfiguration`: `ServerRequestObservationContext` (servlet and reactive); Jersey: `JerseyContext` | all | conv 4.2; convention bean 4.0+ |
| `http.server.active_requests` | gauge | `http.server.requests.active` | the same observations, long task timer of the handler | all | no |
| `jaxrs.server.request.duration` | call | `http.server.requests` (Jersey only) | `JerseyServerMetricsAutoConfiguration`: `JerseyContext` | all | no |
| `http.client.request.duration` | call | `http.client.requests` | 3.5 `HttpClientObservationsAutoConfiguration`; 4.x `RestClient-`, `RestTemplate-`, `WebClientObservationAutoConfiguration`: `ClientRequestObservationContext` (blocking and reactive); gateway: `GatewayContext` | all | convention bean of the application only (`OpenTelemetryApacheHttpClientObservationConvention`, 4.0+) |
| `gateway.route.request.duration` | call | `spring.cloud.gateway.requests` | Spring Cloud Gateway `GatewayMetricsAutoConfiguration` | all | no |
| `graphql.server.request.duration` | call | `graphql.request` | `GraphQlObservationAutoConfiguration`: `ExecutionRequestObservationContext` | all | no |

### Databases and pools

| Zorka metric | Kind | Spring's meter(s) | Producer | Boot | Equal name |
|---|---|---|---|---|---|
| `db.client.operation.duration{db.system.name=mongodb}` | call | `mongodb.driver.commands` | `MongoMetricsAutoConfiguration` | all | no |
| `db.client.operation.duration{db.system.name=redis}` | call | 3.5 `lettuce.command.completion`; 4.x `lettuce` | 3.5 `LettuceMetricsAutoConfiguration`; 4.x `LettuceObservationAutoConfiguration`: `LettuceObservationContext` | all | no |
| `db.client.operation.duration{db.system.name=neo4j}` | call | `db.client.session.run.duration`, `db.client.transaction.run.duration` | `Neo4jObservationAutoConfiguration` with Neo4j's `neo4j-java-driver-observation-micrometer` | 4.0+ | no |
| `db.client.operation.duration{SQL systems}` | call | `r2dbc.query` | `R2dbcObservationAutoConfiguration` with `r2dbc-proxy`: `QueryContext` | all | no |
| `db.client.connection.count` | gauge | `hikaricp.connections.active`, `.idle`, `jdbc.connections.active`, `.idle`, `r2dbc.pool.acquired`, `.idle`, `mongodb.driver.pool.size`, `.checkedout` | `DataSourcePoolMetricsAutoConfiguration`; `ConnectionPoolMetricsAutoConfiguration` (R2DBC); `MongoMetricsAutoConfiguration` | all | application's `ConnectionPoolMetricsHandler` of Neo4j, 4.0+ |
| `db.client.connection.max` | gauge | `hikaricp.connections.max`, `jdbc.connections.max`, `r2dbc.pool.max.allocated` | as above | all | as above |
| `db.client.connection.idle.min` | gauge | `hikaricp.connections.min`, `jdbc.connections.min` | `DataSourcePoolMetricsAutoConfiguration` | all | no |
| `db.client.connection.pending_requests` | gauge | `hikaricp.connections.pending`, `r2dbc.pool.pending`, `mongodb.driver.pool.waitqueuesize` | as `.count` | all | Prometheus: `db.client.connection.pending.requests`, otherwise as `.count` |
| `db.client.connection.timeouts` | counter | `hikaricp.connections.timeout`, `mongodb.driver.pool.checkoutfailed` | as `.count` | all | as `.count` |
| `db.client.connection.wait_time` | call | `hikaricp.connections.acquire` | `DataSourcePoolMetricsAutoConfiguration` | all | Prometheus: Neo4j's observation `db.client.connection.wait.time`, 4.0+ |
| `spring.data.repository.invocation.duration` | call | `spring.data.repository.invocations` (name configurable) | 3.5 `RepositoryMetrics-`, 4.x `DataRepositoryMetricsAutoConfiguration` | all | no |
| `spring.data.repository.reactive.invocations` | counter | `spring.data.repository.invocations` | as above | all | no |
| `cache.requests` | counter | `cache.gets` | `CacheMetricsRegistrarConfiguration` | all | no |

### Messaging, integration

| Zorka metric | Kind | Spring's meter(s) | Producer | Boot | Equal name |
|---|---|---|---|---|---|
| `messaging.client.operation.duration{messaging.system=kafka}` | call | `spring.kafka.template` | Spring Kafka `KafkaTemplate`, or `KafkaRecordSenderContext` with `spring.kafka.template.observation-enabled` | all | no |
| `messaging.client.operation.duration{messaging.system=rabbitmq}` | call | `spring.rabbit.template` | `RabbitTemplate`: `RabbitMessageSenderContext` | all | no |
| `messaging.client.operation.duration{messaging.system=pulsar}` | call | `spring.pulsar.template` | `PulsarTemplate`: `PulsarMessageSenderContext` | all | no |
| `messaging.client.operation.duration{messaging.system=jms}` | call | `jms.message.publish` | `JmsAutoConfiguration`, 4.x `JmsClientConfigurations`: `JmsPublishObservationContext` | all | no |
| `messaging.process.duration{messaging.system=kafka}` | call | `spring.kafka.listener` | listener container, or `KafkaRecordReceiverContext` | all | no |
| `messaging.process.duration{messaging.system=rabbitmq}` | call | `spring.rabbitmq.listener`, with observation `spring.rabbit.listener` | listener container, or `RabbitMessageReceiverContext` | all | no |
| `messaging.process.duration{messaging.system=pulsar}` | call | `spring.pulsar.listener` | listener container: `PulsarMessageReceiverContext` | all | no |
| `messaging.process.duration{messaging.system=jms}` | call | `jms.message.process` | `JmsAnnotationDrivenConfiguration`: `JmsProcessObservationContext` | all | no |
| `messaging.client.sent.messages{messaging.system=kafka}` | counter | `kafka.producer.record.send.total` | `KafkaMetricsAutoConfiguration` | all | no |
| `messaging.client.sent.messages{messaging.system=rabbitmq}` | counter | `rabbitmq.published` | `RabbitConnectionFactoryMetricsPostProcessor` | all | no |
| `messaging.client.consumed.messages{messaging.system=kafka}` | counter | `kafka.consumer.fetch.manager.records.consumed.total` | `KafkaMetricsAutoConfiguration` | all | no |
| `messaging.client.consumed.messages{messaging.system=rabbitmq}` | counter | `rabbitmq.consumed` | `RabbitConnectionFactoryMetricsPostProcessor` | all | no |
| `messaging.kafka.consumer.lag` | gauge | `kafka.consumer.fetch.manager.records.lag` | `KafkaMetricsAutoConfiguration` | all | no |
| `messaging.kafka.consumer.rebalances` | counter | `kafka.consumer.coordinator.rebalance.total` | `KafkaMetricsAutoConfiguration` | all | no |
| `messaging.rabbitmq.confirms` | counter | `rabbitmq.acknowledged_published`, `rabbitmq.not_acknowledged_published` | `RabbitConnectionFactoryMetricsPostProcessor` | all | no |
| `messaging.rabbitmq.returns` | counter | `rabbitmq.unrouted_published` | `RabbitConnectionFactoryMetricsPostProcessor` | all | no |
| `integration.handler.duration` | call | `spring.integration.send` | Spring Integration `MicrometerMetricsCaptorConfiguration` | all | no |

### Jobs, AI, RPC, security, resilience

| Zorka metric | Kind | Spring's meter(s) | Producer | Boot | Equal name |
|---|---|---|---|---|---|
| `job.duration{job.system=spring.scheduling}` | call | `tasks.scheduled.execution` | 3.5 `ScheduledTasksObservabilityAutoConfiguration`, 4.x `ScheduledTasksObservationAutoConfiguration`: `ScheduledTaskObservationContext` | all | no |
| `job.duration{job.system=spring.batch}` | call | `spring.batch.job` | `BatchObservationAutoConfiguration`; 3.5 `BatchJobContext`, 4.x plain `Observation.Context`, told apart by name | all | no |
| `job.duration{job.system=spring.cloud.task}` | call | `spring.cloud.task` | Spring Cloud Task `ObservationTaskAutoConfiguration`: `TaskExecutionObservationContext` | all | no |
| `job.step.duration` | call | `spring.batch.step` | `BatchObservationAutoConfiguration`; 3.5 `BatchStepContext`, 4.x by name | all | no |
| `gen_ai.client.operation.duration` | call | `gen_ai.client.operation` | Spring AI, observation of its models: `ModelObservationContext` | 3.5, 4.1, 4.2 | no |
| `gen_ai.client.token.usage` | counter | `gen_ai.client.token.usage` | Spring AI `ModelUsageMetricsGenerator`, called by its `*MeterObservationHandler` beans | 3.5, 4.1, 4.2 | **yes** |
| `rpc.server.duration{rpc.system=grpc}` | call | `grpc.server` | `GrpcServerObservationAutoConfiguration`: `GrpcServerObservationContext` | 4.1+ | no |
| `rpc.client.duration{rpc.system=grpc}` | call | `grpc.client` | `GrpcClientObservationAutoConfiguration`: `GrpcClientObservationContext` | 4.1+ | no |
| `security.authentication.duration` | call | `spring.security.authentications` | Spring Security `ObservationConfiguration`, reactive too: `AuthenticationObservationContext` | all | no |
| `security.authorization.decisions` | counter | `spring.security.authorizations` | the same, and `MethodObservationConfiguration`: `AuthorizationObservationContext` | all | no |
| `breaker.calls{breaker.system=resilience4j}` | counter | `resilience4j.circuitbreaker.calls`, `….not.permitted.calls` | resilience4j `CircuitBreakerMetricsAutoConfiguration` | all | no |
| `breaker.state` | gauge | `resilience4j.circuitbreaker.state` | the same | all | no |
| `bulkhead.available_permits` | gauge | `resilience4j.bulkhead.available.concurrent.calls` | resilience4j `BulkheadMetricsAutoConfiguration` | all | no |
| `ratelimiter.available_permits` | gauge | `resilience4j.ratelimiter.available.permissions` | resilience4j `RateLimiterMetricsAutoConfiguration` | all | no |
| `retry.calls{retry.system=resilience4j}` | counter | `resilience4j.retry.calls` | resilience4j `RetryMetricsAutoConfiguration` | all | no |

### Servers, executors, application

| Zorka metric | Kind | Spring's meter(s) | Producer | Boot | Equal name |
|---|---|---|---|---|---|
| `tomcat.thread.busy` | gauge | `tomcat.threads.busy` | `TomcatMetricsAutoConfiguration` | all | no |
| `tomcat.thread.count` | gauge | `tomcat.threads.current` | the same | all | no |
| `tomcat.thread.limit` | gauge | `tomcat.threads.config.max` | the same | all | no |
| `tomcat.connection.count` | gauge | `tomcat.connections.current` | the same | all | no |
| `tomcat.connection.limit` | gauge | `tomcat.connections.config.max` | the same | all | no |
| `jetty.thread.busy` | gauge | `jetty.threads.busy` | `JettyMetricsAutoConfiguration` | all | no |
| `jetty.thread.count` | gauge | `jetty.threads.current` | the same | all | no |
| `jetty.thread.idle` | gauge | `jetty.threads.idle` | the same | all | no |
| `jetty.thread.limit` | gauge | `jetty.threads.config.max` | the same | all | no |
| `jetty.thread.queued` | gauge | `jetty.threads.jobs` | the same | all | no |
| `jetty.connection.count` | gauge | `jetty.connections.current` | the same | all | no |
| `executor.active` | gauge | `executor.active` | `TaskExecutorMetricsAutoConfiguration` | all | **yes** |
| `executor.completed` | gauge | `executor.completed` (counter) | the same | all | **yes**, other type |
| `executor.pool.max` | gauge | `executor.pool.max` | the same | all | **yes** |
| `executor.pool.size` | gauge | `executor.pool.size` | the same | all | **yes** |
| `executor.queue` | gauge | `executor.queued` | the same | all | no |
| `logging.events` | counter | `logback.events`, `log4j2.events` | `Logback-`, `Log4J2MetricsAutoConfiguration` | all | no |
| `spring.application.started.time` | gauge | `application.started.time` | `StartupTimeMetricsListenerAutoConfiguration` | all | no |
| `spring.application.ready.time` | gauge | `application.ready.time` | the same | all | no |
| `tls.certificate.expiry` | gauge | `ssl.chain.expiry` | 3.5 `SslObservability-`, 4.x `SslMetricsAutoConfiguration` | all | no |

### JVM and process

| Zorka metric | Kind | Spring's meter(s) | Producer | Boot | Equal name |
|---|---|---|---|---|---|
| `jvm.memory.used` | gauge | `jvm.memory.used` | `JvmMetricsAutoConfiguration` | all | **yes** |
| `jvm.memory.limit` | gauge | `jvm.memory.max` | the same | all | conv |
| `jvm.gc.duration` | call | `jvm.gc.pause` | the same | all | no: Micrometer has the name (`JvmGcMeterConventions`, 1.16+), Boot creates `JvmGcMetrics` without it |
| `jvm.thread.count` | gauge | `jvm.threads.live`, `.daemon` | the same | all | conv |
| `jvm.thread.started` | counter | `jvm.threads.started` | the same | all | no |
| `jvm.class.count` | gauge | `jvm.classes.loaded` | the same | all | conv |
| `jvm.class.loaded` | counter | `jvm.classes.loaded.count` | the same | 4.0+ | conv |
| `jvm.class.unloaded` | counter | `jvm.classes.unloaded` | the same | all | conv |
| `jvm.cpu.time` | counter | `process.cpu.time` | `SystemMetricsAutoConfiguration` | all | conv |
| `jvm.cpu.recent_utilization` | gauge | `process.cpu.usage` | the same | all | conv |
| `jvm.file_descriptor.count` | gauge | `process.files.open` | the same | all | no |
| `jvm.file_descriptor.limit` | gauge | `process.files.max` | the same | all | no |
| `process.uptime` | gauge | `process.uptime` | the same | all | **yes** |

### No counterpart

The remark names meters that look close but measure something else, or that only the
application's own code creates.

| Zorka metric | Kind | Remark |
|---|---|---|
| `breaker.transitions` | counter | – |
| `bulkhead.calls` | counter | – |
| `cache.operations` | counter | `cache.puts` and `cache.evictions` count part of it, inside the cache |
| `concurrency_limit.calls` | counter | – |
| `concurrency_limit.in_progress` | gauge | – |
| `concurrency_limit.wait.duration` | call | – |
| `db.client.connection.idle.max` | gauge | – |
| `db.client.response.returned_rows` | counter | – |
| `executor.rejected` | counter | – |
| `hibernate.flush.duration` | call | `hibernate.flushes` counts, without a time |
| `http.client.connection.count` | gauge | `httpcomponents.httpclient.pool.*` only if the application binds it |
| `http.client.connection.max` | gauge | as above |
| `http.client.connection.pending_requests` | gauge | as above |
| `http.client.open_connections` | gauge | `reactor.netty.*` only if the application switches it on |
| `http.client.request.body.codec.duration` | call | – |
| `http.server.request.body.codec.duration` | call | – |
| `http.server.response.body.codec.duration` | call | – |
| `http.server.stream.duration` | call | – |
| `integration.gateway.timeouts` | counter | – |
| `integration.poll.count` | counter | `spring.integration.receive` counts received messages, not polls |
| `integration.route.duration` | call | – |
| `job.last_success.time` | gauge | – |
| `job.misfires` | counter | – |
| `job.schedule.delay` | call | – |
| `job.step.items` | counter | `spring.batch.item.*` time items, without the outcome of the step |
| `jpa.lock.failures` | counter | `hibernate.optimistic.failures` counts one of the kinds |
| `mail.client.operation.duration` | call | `mail.send` (4.0+) only if the application uses `InstrumentedTransport` |
| `messaging.kafka.dlt.messages` | counter | – |
| `messaging.kafka.listener.failed_attempts` | counter | `spring.kafka.listener{result=failure}` has a time per call, not the attempt |
| `messaging.pulsar.nacked.messages` | counter | – |
| `messaging.pulsar.redelivered.messages` | counter | – |
| `mybatis.statement.duration` | call | – |
| `netty.eventloop.pending_tasks` | gauge | `netty.eventexecutor.tasks.pending` only if the application binds it |
| `netty.server.connection.count` | gauge | – |
| `ratelimiter.calls` | counter | – |
| `retry.attempts` | counter | – |
| `security.token.validation.duration` | call | – |
| `security.webauthn.registration.duration` | call | – |
| `soap.server.request.duration` | call | `soap.server.requests` (Spring WS 5.1) only if the application configures it |
| `spring.application.availability` | gauge | – |
| `spring.application.ready` | gauge | – |
| `spring.data.aggregate.operation.duration` | call | – |
| `spring.health.check.duration` | call | – |
| `spring.health.status` | gauge | – |
| `spring.tx.completion.duration` | call | – |
| `tomcat.thread.queued` | gauge | – |
| `undertow.connection.count` | gauge | – |
| `undertow.connection.limit` | gauge | – |
| `undertow.thread.busy` | gauge | – |
| `undertow.thread.count` | gauge | – |
| `undertow.thread.limit` | gauge | – |
| `undertow.thread.queued` | gauge | – |
| `websocket.server.active_sessions` | gauge | – |

Notes on single rows:

- Spring's meter exists only with a setting that is **off by default**: `tomcat.*` (`server.tomcat.mbeanregistry.enabled`), `spring.rabbit.template` (`spring.rabbitmq.template.observation-enabled`),
  `spring.pulsar.*` (`spring.pulsar.template.observations-enabled`, `….listener.observation-enabled`), `http.server.requests.active` in 4.2 (`….include-active-long-task-timer`). `cache.gets` needs a
  cache that keeps statistics. `http.server.requests.active` can be switched off in 3.5 (`management.observations.long-task-timer.enabled`) and in 4.0 and 4.1 (`management.metrics.observations.ignored-meters`).
- `spring.batch.job` and `.step` have no context class of their own in 4.x.
- 3.5 gives Batch its timers through the global registry (`AbstractJob`: `Metrics.globalRegistry`); only `spring.batch.item.*`, `.chunk.write` and
  `.job.active` go there, and none of them is on the list.
- Cassandra, Elasticsearch, LDAP, mail, SOAP, HTTP client pools and Reactor Netty have Micrometer support that Boot does not switch on. Such
  meters are the application's.

### Equal names

What a Prometheus registry holds, from runs on 4.2.1 (rows *conv*: with the property). A name is there once, with one set of tag keys and one type:
Spring's meter where it exists, else Zorka's.

| Zorka metric | Spring's meter exists (the normal case) | it does not (binder switched off) |
|---|---|---|
| `jvm.memory.used` | `jvm_memory_used_bytes{area,id}` gauge | `jvm_memory_used_bytes{jvm_memory_pool_name,jvm_memory_type}` gauge |
| `process.uptime` | `process_uptime_seconds` gauge | `process_uptime_seconds` gauge |
| `executor.active` | `executor_active_threads{name}` gauge | `executor_active{executor_name}` gauge |
| `executor.completed` | `executor_completed_tasks_total{name}` counter | `executor_completed{executor_name}` gauge |
| `executor.pool.max` | `executor_pool_max_threads{name}` gauge | `executor_pool_max{executor_name}` gauge |
| `executor.pool.size` | `executor_pool_size_threads{name}` gauge | `executor_pool_size{executor_name}` gauge |
| `gen_ai.client.token.usage` (jar only, not run) | `gen_ai_client_token_usage_total{…}` counter with Spring AI's tags | `gen_ai_client_token_usage_total{…,gen_ai_token_type}` counter |
| conv `http.server.request.duration` | `http_server_request_duration_seconds{error,error_type,http_request_method,http_response_status_code,http_route,outcome,url_scheme}` summary, with `_max` | the same name with `{error_type,http_request_method,http_response_status_code,http_route}` summary |
| conv bean `http.client.request.duration` (jar only, not run) | `http_client_request_duration_seconds{error,error_type,http_request_method,http_response_status_code,outcome,server_address,server_port}` summary, with `_max` | the same name with `{error_type,http_request_method,http_response_status_code,server_address}` summary |
| Neo4j `db.client.connection.count` (jar only, not run) | `db_client_connection_count{db_client_connection_pool_name,db_client_connection_state,db_system_name}` gauge | the same name with `{db_client_connection_pool_name,db_client_connection_state}` gauge |
| Neo4j `db.client.connection.max`, `.pending.requests` (jar only, not run) | `db_client_connection_max`, `db_client_connection_pending_requests`, each `{db_client_connection_pool_name,db_system_name}` gauge | the same names with `{db_client_connection_pool_name}` gauge |
| Neo4j `db.client.connection.timeouts` (jar only, not run) | `db_client_connection_timeouts_total{db_client_connection_pool_name,db_system_name}` counter | the same name with `{db_client_connection_pool_name}` counter |
| Neo4j `db.client.connection.wait.time` (jar only, not run) | `db_client_connection_wait_time_seconds{db_client_connection_pool_name,db_system_name,error}` summary, with `_max` | the same name with `{db_client_connection_pool_name,error_type}` summary |
| conv `jvm.memory.limit` | `jvm_memory_limit_bytes{jvm_memory_pool_name,jvm_memory_type}` gauge | the same name and keys, gauge |
| conv `jvm.thread.count` | `jvm_thread_count_threads{jvm_thread_state}` gauge | `jvm_thread_count{jvm_thread_daemon}` gauge |
| conv `jvm.class.count` | `jvm_class_count_classes` gauge | `jvm_class_count` gauge |
| conv `jvm.class.loaded`, `.unloaded` | `jvm_class_loaded_classes_total`, `jvm_class_unloaded_classes_total` counter | `jvm_class_loaded_total`, `jvm_class_unloaded_total` counter |
| conv `jvm.cpu.time` | `jvm_cpu_time_ns_total` counter | `jvm_cpu_time_seconds_total` counter |
| conv `jvm.cpu.recent_utilization` | `jvm_cpu_recent_utilization` gauge | `jvm_cpu_recent_utilization_ratio` gauge |

- With the conventions switched on, `jvm.memory.used` has the same tag keys on both sides; even so the net lets only one of them in.
- The names above that differ in Prometheus are still equal in Micrometer and OTLP, so the rule is the same. For Neo4j's `db.client.connection.wait.time` and `.pending.requests` it is the other way
  round: Zorka's are `….wait_time` and `….pending_requests`, equal in Prometheus only. In OTLP both stay side by side.
- **HTTP client.** The convention (`OpenTelemetryApacheHttpClientObservationConvention`, 4.0+) is a bean of the application and covers the Apache client only. Once it reports its first call, Zorka's metric leaves the registry
  for **all** HTTP clients. Those Spring observes still have `http.client.requests`; the others have nothing.
- **Neo4j** (4.0+, `neo4j-java-driver-observation-micrometer`; jars 6.1.0 and 6.3.0). Two names equal Zorka's only **after** Prometheus' conversion: the observation
  `db.client.connection.wait.time` (`DefaultPooledConnectionAcquireConvention`) and the gauge `db.client.connection.pending.requests`. That gauge, `.count`, `.max` and `.timeouts` come from `ConnectionPoolMetricsHandler`,
  which an application has to create. Zorka does not measure Neo4j's pool, so this is no overlap but a
  clash: an application with Neo4j and a JDBC, R2DBC, MongoDB or Redis pool loses Zorka's metric of that name for the other pools. Those of Spring (`hikaricp.*`, `r2dbc.pool.*`, `mongodb.driver.pool.*`) stay; a Redis pool has none.
- An application's own convention, or a changed name (`management.observations.http.server.requests.name`), can make further names equal. The
  safety net applies.
- OTLP: `process.uptime` is in milliseconds from Spring and in seconds from Zorka. It matters only to those who compare with the native outputs.

## 10. Upkeep check

### Point 10

**Choice.** No code depends on what Spring measures, so a new Boot line cannot break anything silently. Two checks remain:

| Check | Where | Fails when |
|---|---|---|
| The table for the guide is complete | unit test in the Quickcheck; inputs: the table as a text resource (Zorka name, label value, Spring names, Boot lines, equal-name mark) and the golden files of `agent/zorka-instrument` | a declared metric has no row, or a row names a metric that no longer exists |
| Real meters | suite `embedded`, each Boot line, on and off, and on 4.2 with OpenTelemetry conventions | a meter that exists with Zorka off is missing or has other tags with Zorka on; a Zorka metric with data is absent and has no equal-name mark; Micrometer logs a refused or failed registration |

The second check finds new equal names among what its applications use. For the others the safety net acts, and its message names the metric.
Spring's names in the table are documentation. They are looked at when a Boot line is added; a stale one misleads a reader but changes no metric.

**Reason.** The effort should match what can break. **Rejected.** A static scan of each line's jars, which C would need: it would guard a table of the guide.

## 11. Worked examples

A servlet application on Boot 4.2.1 with a Hikari pool, Spring Data JDBC, a Caffeine cache, one `RestClient` and the real Agent; five requests to
`/a/{id}`, each calling `/b`. Scraped from Prometheus and decoded from what `OtlpMeterRegistry` sent; shortened to the interesting lines, tags cut with
`…`. Meters in Prometheus: 79 with Zorka off, 118 with Zorka on. The same runs on 3.5.16, 4.0.11 and 4.1.4 differ only in names that Boot itself changed.

### Prometheus

Off, the same as without the Agent:

```
http_server_requests_seconds_count{error="none",…,method="GET",status="200",uri="/a/{id}"} 5
http_client_requests_seconds_count{client_name="127.0.0.1",…,uri="/b"} 5
hikaricp_connections_max{pool="HikariPool-1"} 10.0
executor_active_threads{name="applicationTaskExecutor"} 0.0
jvm_memory_used_bytes{area="heap",id="G1 Old Gen"} 3.3379616E7
process_uptime_seconds 22.61
app_requests_total 5.0
```

On: all of the above, and

```
http_server_request_duration_seconds_count{error_type="",http_request_method="GET",http_response_status_code="200",http_route="/a/{id}"} 5
http_client_request_duration_seconds_count{error_type="",http_request_method="GET",http_response_status_code="200",server_address="127.0.0.1"} 10
db_client_connection_max{db_client_connection_pool_name="HikariPool-1"} 10.0
db_client_operation_duration_seconds_count{db_operation_name="COMMIT",db_system_name="h2database",error_type="",…} 10
spring_tx_completion_duration_seconds_count{error_type="",spring_tx_outcome="commit"} 5
cache_requests_total{cache_name="c1",cache_result="hit"} 4.0
http_server_active_requests 0.0
tomcat_thread_busy{tomcat_connector_name="http-nio-auto-1"} 0.0
```

- The first three lines are duplicates of Spring's under Zorka's names. The others are new: Spring has no meter for them, or not with Boot's defaults
  (cache without statistics, Tomcat's MBean registry off, no long task timer in 4.2).
- `executor.active`, `jvm.memory.used` and `process.uptime` are there once, Spring's.
- The HTTP client count is 10, because the test's own JDK `HttpClient` made five more requests that Spring never sees.

### OTLP

```
off   http.server.requests          [milliseconds] HISTOGRAM {method=GET, status=200, uri=/a/{id}, …} n=5
      hikaricp.connections.max      []             GAUGE     {pool=HikariPool-1} 10
      process.uptime                [milliseconds] GAUGE     22766
      app.requests                  []             SUM       5
on    … all of the above, and
      http.server.request.duration  [milliseconds] HISTOGRAM {error.type='', http.request.method=GET, http.response.status_code=200, http.route=/a/{id}} n=5
      db.client.connection.max      []             GAUGE     {db.client.connection.pool.name=HikariPool-1} 10
      db.client.operation.duration  [milliseconds] HISTOGRAM {db.operation.name=CREATE, db.system.name=h2database, error.type='', …} n=1
      tomcat.thread.busy            []             GAUGE     {tomcat.connector.name=http-nio-auto-1} 0
```

## 12. Tests, parts of `METRICS`, limits

### Tests

| Level | What |
|---|---|
| Unit, zorka-core | comparison: new, removed, overflow series; full set at subscription; end during a cycle; failing consumer; a series removed and added again between two cycles (remove row first); last metric removed; supplier with falling totals, read by several threads at once |
| Unit, Adapter, on the oldest and newest Micrometer | all 124 names against `MetricNames`; tags with absent values; step and Prometheus registry; the safety net: equal id, equal name, other type, both orders, `_` against `.`, names equal only through `_total` or the unit (`cache.requests.total`, `spring.tx.completion.duration.seconds`, `jvm.memory.used.bytes`), equal names with another unit, a gauge named like a part of a timer or summary (`_count`, `_sum`, `_max`) and the scrape after it, a `TimeGauge` (`process_uptime`, `db.client.connection.wait.time`); equal id of the same type, application first, then a remove row: the application's meter stays; an accepting filter before the net (both orders, same and other tags, remove row); a filter that drops a tag, so that two rows of Zorka become one (no equal-name message, the first stays); a filter before the net that drops the row tag (two series, no wait, no message); a filter that renames Zorka's meter to a name of the application, before and after the net, both orders; Zorka's registration held up for 30, 300 and 1500 ms while the application registers an equal name; two threads that meet one timer of Zorka's through `_count` and `_sum`; an `onMeterAdded` listener that registers an equal name while another thread removes Zorka's: both threads finish; a denied meter looked up many times (no lock, keys not computed again); two leaves with registration through the composite, in a leaf and through `Metrics`; two threads at once; `destroy` during a call of the consumer (no exception, no meter left); closed registry; registry visible in two contexts |
| Suite `embedded`, four Boot lines | on and off × Prometheus and OTLP; Spring's and the application's meters unchanged; counts equal the number of requests, OTLP intervals summed; Spans equal on and off; OpenTelemetry conventions on 4.2; two registries and a user-defined composite; two contexts, closed context with a last push, DevTools; no registry; no Micrometer |

### Parts

| # | Part | Needs |
|---|---|---|
| 1 | Agent side: subscription, comparison, monotonic suppliers, split of `MetricsModule` | `AGENT-CORE` |
| 2 | Publishing in the Adapter: meters, tags, units, removal, registries and contexts, safety net, switch, no Micrometer | 1, `PACKAGING` |
| 3 | Suite `embedded`: metrics on all lines; table for the guide and its test | 2 |

No part for native outputs (§ 13), and none for percentiles (§ 4). For comparison: A adds the mapping and its checks per line (5 parts), C adds the
list with conditions, the switching off, and the upkeep check (6 parts).

### Limits for the guide

- Metrics appear up to `metrics.interval` (10 s) after their first event. Observed values are up to 10 s old.
- What both sides measure is there twice, under two names; use one of them, and switch the other off if series cost money.
- Zorka's timers have no percentiles, histograms, SLOs or maximum; Spring's have.
- A filter that drops a tag of Zorka's meters loses counts.
- `metrics.filter.*` and `metrics.attr.*` do not apply; `management.metrics.*` does.
- On an equal name, Spring's or the application's meter stays and Zorka's metric is absent from that registry, with all its series: executors that are not beans have no `executor.active`,
  `.completed`, `.pool.size` and `.pool.max`, and the application's own OpenTelemetry convention for the Apache client removes `http.client.request.duration` for all clients.
- "Equal" includes names that only Prometheus makes equal, such as an own counter `cache.requests.total` beside Zorka's `cache.requests`, and names that
  Prometheus gives to the parts of a timer or summary, such as an own summary `db.client.connection` beside Zorka's `db.client.connection.count`.
- A naming convention set on a registry after the start is not seen when names are compared.
- A registry that is no bean and is added to a composite after the start gets no Zorka metrics, although Spring's reach it.
- `management.metrics.*` does not reach Zorka's meters in registries that are only part of a user-defined composite and no beans.
- Requests of registries that push over HTTP appear in `http.client.request.duration`.

## 13. Go/no-go: Micrometer's metrics in native outputs

**Question.** Should Spring's meters and the application's own also reach the Agent's native outputs, that is Zabbix keys and the Prometheus endpoint?
**Decision: no-go** (user, 2026-12-25). InfluxDB, Graphite and OpenTSDB were left out, since those outputs are to be removed from Zorka.

### Gains

| Output | Who would need it in an embedded setup | Without it |
|---|---|---|
| Zabbix | sites that monitor with Zabbix and want `app.orders` beside `http.server` keys, with Zorka's templates | two ways, see below |
| Prometheus endpoint | nobody found: the application has `/actuator/prometheus`, with all of Zorka's metrics through this design | `micrometer-registry-prometheus` |

Embedded, the native outputs are off by default. Only Zabbix has no registry in Micrometer. The same holds for Spring's meters that Zorka has no metric for (`disk.free`,
`system.cpu.usage`, `jvm.buffer.*`, `tomcat.sessions.*`): in Micrometer they stand beside Zorka's already, so building them again as Zorka metrics would help the
native outputs only.

### Zabbix without it

**1. Application's Prometheus endpoint.** Zabbix can poll `/actuator/prometheus` with one HTTP agent item and take values and discovery from it with
Prometheus preprocessing. It needs no agent key and covers Zorka's, Spring's and the application's meters. This is a documented feature of the Zabbix
server; it was not run here.

**2. Micrometer's JMX registry through the Agent's keys.** Run on Boot 4.2.1 with `micrometer-registry-jmx` and `zabbix = yes`, asked over Zabbix' protocol:

```
zorka.jmx["java","metrics:name=appRequests,type=meters","Count"]                                             -> 5
zorka.jmx["java","metrics:name=httpServerRequests.error.none.….status.200.uri./b,type=timers","Count"]       -> 5
zorka.jmx["java","metrics:name=httpServerRequests.error.none.….status.200.uri./b,type=timers","95thPercentile"] -> 19.83
zabbix.discovery["java","metrics:type=timers,*","name","type"]
  -> {"data":[{"{#TYPE}":"timers","{#NAME}":"hikaricpConnectionsUsage.pool.HikariPool-1"},
              {"{#TYPE}":"timers","{#NAME}":"httpServerRequests.error.none.….uri./a/{id}"}, …]}
```

It works without new code, discovery and percentiles included. Limits: tags are part of one long name, not macros of their own; the times have no unit in the
name; every key property must be listed in the discovery key, or the result is empty.

### Complexity of "go"

- **Sketch.** The Adapter offers a snapshot of all meters except Zorka's own; the Agent asks for it once per collector cycle over the Bridge.
- **Zabbix.** The keys are families with a fixed set of labels, declared by Modules. Micrometer's meters have free names and tags, so this needs a new
  generic key and discovery (`micrometer[<name>,<tags>,<statistic>]`), rules for quoting, and templates for Spring's most used meters.
- **Prometheus endpoint.** `OtelSample` from a `Meter`: kinds, units, buckets and percentiles need a mapping, and name clashes come back inside the Agent.
- **Changed classes.** `MetricCollector`, `PrometheusPushOutput`, the Zabbix key registry, `MetricsModule`; a snapshot in the Adapter; filters for both sides.
- **Effort.** Three Issues: snapshot and bridge; Zabbix keys, discovery, template; Prometheus and tests on four lines. All meters of the
  application would be read every 10 s on one thread, slow gauges among them.

### Reason for no-go

Prometheus is served by Micrometer's own registry, and Zabbix has two ways today, one of them without the Agent. The feature would rebuild part of
Micrometer inside the Agent for outputs that are off by default. The guide describes both Zabbix ways instead.

**What would open the question again:** users who monitor only with Zabbix, may not open an HTTP endpoint and need tags as macros. The smallest useful scope would then
be Zabbix only: the read-only snapshot, one generic key and one discovery key, selected by a list of name patterns that is empty by default.
