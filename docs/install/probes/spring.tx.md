---
layout: docs
title: "Probe Group spring.tx"
short: "spring.tx"
comment: "Spring transaction commits and rollbacks, with the rollback cause"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 86
---

The Probe Group `spring.tx` (Module `db/springtx`) records every physical commit and rollback of a Spring transaction
manager (`AbstractPlatformTransactionManager`): as a metric, and as the outcome and the rollback cause on the Span the
transaction ends in. It creates no Span and registers no transaction listener or synchronization.

The Module is created by its Module Triggers `org.springframework.transaction`, `org.springframework.jdbc.datasource`,
`org.springframework.orm`, `org.springframework.jms.connection`, `org.springframework.kafka.transaction` and
`org.springframework.amqp.rabbit.transaction`, or listed in `modules`, for example `modules = init, db/springtx`.

## Key and default

- Key `spring.tx.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `spring.tx.instrument = no` no Probe of the group is registered and its metric is not exported. No data options and no obsolete keys.
- The metric needs no tracer; the Span attributes need `tracer = yes`.

## Libraries and Boot lines

- Library Spring Transaction (`spring-tx`) 6.0 to 7.1, managed by every Boot line from 3.0 to 4.2.
- Managers built on `AbstractPlatformTransactionManager` are covered: DataSource and JDBC, JPA, JTA, and the JMS, Kafka and RabbitMQ managers; for a manager of a package outside the Module Triggers see Limits.

## Probes

- Probe `SPRING_TX_COMMIT`: hooks `doCommit(DefaultTransactionStatus)` of every subclass of `org.springframework.transaction.support.AbstractPlatformTransactionManager`; times a commit.
- Probe `SPRING_TX_ROLLBACK`: hooks `doRollback(DefaultTransactionStatus)` in the same way; times a rollback.
- Probe `SPRING_TX_CAUSE`: hooks `TransactionAspectSupport#completeTransactionAfterThrowing` (Spring 6), `TransactionTemplate#rollbackOnException` and `AbstractPlatformTransactionManager#doRollbackOnCommitException`; remembers the class of the exception while they run.
- Probe `SPRING_TX_CAUSE_ARG3`: hooks `completeTransactionAfterThrowing` of Spring 7, the same way.
- Spring calls `doCommit` and `doRollback` only for the physical transaction: participating and savepoint scopes are not counted. A commit of a rollback-only transaction is a rollback.

## Trace Types and attributes

- No Trace Type: the group adds attributes to the Span that is open when the transaction completes, for example the server Span of a request.
- `spring.tx.outcome`: `commit` (set when the commit succeeded) or `rollback` (set also when the rollback failed).
- `spring.tx.rollback_cause`: the class name of the exception that caused the rollback; absent for a rollback without one, for example an explicit `rollback()` (for rollback-only transactions see Limits).
- Names are described in `install/common/names.md`.

## Metrics

- Metric `spring.tx.completion.duration` (a call metric, seconds, with `error.type`), label `spring.tx.outcome` (`commit`, `rollback`): Prometheus `spring_tx_completion_duration_seconds_count` and `spring_tx_completion_duration_seconds_sum`; Zabbix keys `spring.tx.completion.calls[{#OUTCOME}]`, `spring.tx.completion.errors`, `spring.tx.completion.time`, `spring.tx.completion.max`, `spring.tx.completion.avg1`, `spring.tx.completion.avg5`, `spring.tx.completion.avg15` and `spring.tx.completion.threads` with the same arguments, and `spring.tx.completion.discovery`. `spring.tx.completion.threads` is not measured for this group and reads 0.

## Template

- File `templates/zabbix7/zorka_spring_tx.yaml`; templates `Zorka spring.tx` and `Zorka spring.tx active`; the `spring.tx.completion.*[]` items with the totals, and discovery `spring.tx.completion.discovery[]` with item prototypes.

## Limits

- One Span has one outcome: with several transactions completing in it, the last completion wins. `spring.tx.rollback_cause` is that of the last rollback that had a cause.
- A failed commit that Spring does not follow with a rollback is counted with its `error.type`, and leaves no outcome on the Span.
- A transaction that completes outside a Span is in the metric only.
- A commit or rollback that starts while another `doCommit` or `doRollback` runs on the same thread (for example a `REQUIRES_NEW` method called from a JPA entity listener during the flush of a commit) is neither counted nor put on a Span.
- A rollback-only transaction can name an exception that did not cause its rollback: when the transactional method throws one that its rollback rules do not roll back for (for example a checked exception), Spring commits, which rolls back, and `spring.tx.rollback_cause` is that exception.
- A manager in a package outside the Module Triggers (the application's own, or for example that of Spring Batch or Spring Data MongoDB) may load before the Module is created and is then not measured; list `db/springtx` in `modules` for it.
- Reactive transactions (`AbstractReactiveTransactionManager`, `TransactionalOperator`) are not covered.
- The lifetime of a transaction from begin to completion, its propagation, isolation, timeout and savepoints are not recorded.
