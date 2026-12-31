# 0002 Event delivery guarantees

## Status

Accepted.

## Context

A state change and its events must not drift apart: an event must exist exactly when the change was committed, and it
must reach Kafka even if the process stops at any point. Postgres and Kafka have no transaction in common.

## Options considered

- **Send to Kafka inside the use case.** Simple, but a rollback after the send publishes an event for a change that
  never happened, and a crash before the send loses it.
- **Change data capture from the write-ahead log.** No polling and no relay to write, but it needs a connector
  platform and a replication slot to operate, which is too much for a reference service.
- **Kafka transactions and exactly-once processing.** They cover reads and writes within Kafka only. The outbox and
  the effect of the consumer are in Postgres, so duplicates still have to be handled.
- **Several relays splitting the pending rows with `skip locked`.** More throughput, but two events of one aggregate
  could be sent by two relays in either order.
- **Transactional outbox, one active relay, idempotent consumer.**

## Decision

The transactional outbox. A use case stores its events in `outbox_event` in the transaction of the state change. The
relay holds an advisory lock while it publishes a batch, so only one relay is active, and sends the events of one
aggregate one after another, each acknowledged before the next. The consumer records every event id in
`consumed_event` in the transaction of its effect and commits the Kafka offset afterwards.

Guaranteed:

- Delivery at least once.
- The first deliveries of the events of one aggregate are in the order they happened.
- The effect of an event is applied once per event id in this database.

Not guaranteed:

- Exactly once in Kafka: a topic can hold an event twice, also after later events of its aggregate.
- Any order between aggregates.
- Order across a change of the partition count of the topic.

## Consequences

- One active relay limits the throughput.
- A database transaction stays open while Kafka answers. The producer timeouts bound it.
- An event that cannot be published stays pending and holds back the batches behind it, visibly in the log.
- A record the consumer can never process, such as one it cannot decode or one whose amount no longer fits the total,
  is kept in `dead_letter` and the consumer moves on. Nothing reprocesses it.
- `outbox_event` and `consumed_event` grow until a retention job exists. A `consumed_event` row may only be removed
  once its event cannot be delivered again.
