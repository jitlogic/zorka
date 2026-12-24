# Annotated orders application

A small Spring Boot service that takes orders. Its business logic is monitored with
[`zorka-annotations`](../../docs/ANNOTATIONS_GUIDE.md). It needs no database or other service.

> **Preliminary.** The agent does not act on the annotations yet. The tables show what it is planned to record.

## Run

From the root of the zorka repository (JDK 21):

```sh
./mvnw -pl samples/annotated-orders-app -am package -DskipTests
java -jar samples/annotated-orders-app/target/annotated-orders-app.jar
```

To monitor it, add `-javaagent:<zorka-home>/zorka.jar=<zorka-home>` with `tracer = yes`, `tracer.min.trace.time = 0` and
`tracer.min.method.time = 0` in `zorka.properties`: the calls here are much shorter than the default limits.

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
