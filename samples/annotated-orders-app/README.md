# Annotated orders application

A small Spring Boot service that takes orders. Its business logic is monitored with
[`zorka-annotations`](../../docs/ANNOTATIONS_GUIDE.md). It needs no database or other service.

## Run

From the root of the zorka repository (JDK 21):

```sh
./mvnw -pl samples/annotated-orders-app -am package -DskipTests
java -jar samples/annotated-orders-app/target/annotated-orders-app.jar
```

To monitor it, add `-javaagent:<zorka-home>/zorka.jar=<zorka-home>` to the `java` command, where `<zorka-home>` is the
[agent's directory](../../docs/install/common/start.md#agent-directory-layout), with these settings in its `zorka.properties`:

```properties
tracer = yes
# the calls here are much shorter than the default limits
tracer.min.trace.time = 0
tracer.min.method.time = 0
# the first request loads classes and makes more calls than a trace keeps by default
tracer.max.trace.records = 100000
# a request and the spans inside it are one trace
tracer.distributed = yes
```

The report job runs every minute; add `--orders.report-interval=1000` after the jar to see it every second. Orders are
kept in memory; `--orders.storage-delay=5` makes storing and finding one take 5 ms, as a database would.

- Traces are in [zico](../../docs/install/monitor/zico3.md), which has to run at `http://127.0.0.1:8640`, where the agent
  sends them by default.
- Metrics are Zabbix keys of the agent, on port 10055, for example `app.order.place.calls[]`.
- For Prometheus add `zorka.http = yes` and `prometheus = yes`; the metrics are then at `http://localhost:8641/metrics`.

```sh
curl -H 'Content-Type: application/json' http://localhost:8080/orders -d '{"id": "o1", "channel": "WEB",
  "customer": {"id": "c1", "tier": "gold"}, "items": [{"sku": "BOOK", "quantity": 50, "price": 30}]}'
curl http://localhost:8080/orders/o1
```

51 pieces of `LAMP` are out of stock, and a total over 5000 is declined: both give a rejected order.

## What is recorded

| Class | Annotations | In the trace | Metrics |
|---|---|---|---|
| `OrderController` | none | the HTTP request, traced by the agent itself | the agent's HTTP metrics |
| `OrderService.place` | `@Trace`, `@Timed`, `@Counter`, `@Failure`, `@Attr` | span `place-order` with `order.id`, `order.channel`, `order.customer`, `order.status`; `order.id` also on the HTTP request | `app.order.place.duration`, `app.order.large`, `app.order.items`, all by `order.channel` |
| `OrderService.find` | `@Timed`, `@Failure`, `@Attr` | `order.id` on the HTTP request | `app.order.find.duration`; an unknown order is not an error |
| `InventoryService` | `@TracePoint` on the class, `@Attr` | `reserve` and `release` in the call tree, with `inventory.items` and `inventory.reserved` on `reserve` | – |
| `PaymentService.charge` | `@Trace`, `@Timed`, `@Label` | span `charge gold` or `charge standard`, from an amount of 100 | `app.payment.duration` by `customer.tier` |
| `OrderReportJob.report` | `@Attr`, `@Gauge` | every minute a trace of type `job`, made by the agent itself for `@Scheduled`, with `order.count` | `app.order.known` |

A rejected order counts as failed with `error.type` `rejected`, although `place` returns normally.
