# Reference service

A small order and payment service that lives next to the library. It shows how a service can be built around a domain
model that has no framework or I/O dependencies.

It is **not published**: no artifact is built for consumers, and no published module depends on it. The build fails if
either changes.

## Modules

| Module            | Contents                                                                    |
|-------------------|-----------------------------------------------------------------------------|
| `domain`          | order and payment model, domain events, use cases and ports                 |
| `persistence`     | Flyway migrations, the jOOQ adapters of the ports on Postgres and the outbox |
| `messaging`       | relay from the outbox to Kafka and the consumer that sums customer spend    |
| `api`             | the HTTP API as an http4k contract with its OpenAPI document                |
| `container-tests` | tests of the adapters against a real Postgres and Kafka                     |

Further modules follow the boundaries described in ADR 0001.

The jOOQ classes are generated from the migrations during the build, without a database.

## HTTP API

`referenceApi` in the `api` module builds the handler. Its OpenAPI 3.1 document is served at `/openapi.json`; the
approved copy is [`openapi.json`](api/src/test/resources/golden/openapi.json).

| Request                              | Effect                          |
|--------------------------------------|---------------------------------|
| `POST /orders`                       | places an order                 |
| `GET /orders/{orderId}`              | reads an order                  |
| `POST /orders/{orderId}/cancellation` | cancels a placed order         |
| `POST /orders/{orderId}/payment`     | pays a placed order             |
| `GET /orders/{orderId}/payment`      | reads the payment of an order   |

- Every POST needs an `Idempotency-Key` header and a body of at most 64 KiB. Repeating a request with its key replays
  the response. The keys are kept in memory: they are lost on restart and not shared between instances.
- Errors are problem details (RFC 9457) and every response carries an `X-Request-Id`.
- There is no authentication, so all callers share one idempotency key space. Do not expose the service.

## Event delivery

1. A use case stores its state change and its events in one transaction, the events in `outbox_event`.
2. `OutboxRelay` publishes the pending events to Kafka, keyed by aggregate, and marks them published.
3. `CustomerSpendConsumer` adds each paid order to the total of its customer once per event id. A record it can never
   process is kept in `dead_letter`.

Delivery is at least once. [ADR 0002](adr/0002-event-delivery-guarantees.md) states what is and is not guaranteed.

## Build

From the repository root:

```bash
./gradlew :reference-service:domain:check                    # compile, ktlint, tests, dependency check
./gradlew :reference-service:container-tests:containerTest   # tests against Postgres and Kafka, needs Docker
```

`./gradlew build` includes these modules and needs no Docker: it compiles the container tests but does not run them.

## Architecture decisions

New records start from [the template](adr/template.md).

- [0001 Architecture style and module boundaries](adr/0001-architecture-style-and-module-boundaries.md)
- [0002 Event delivery guarantees](adr/0002-event-delivery-guarantees.md)
