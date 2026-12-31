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
| `app`             | configuration, wiring, the HTTP server, telemetry and the local setup       |
| `container-tests` | tests of the adapters and the whole service against a real Postgres and Kafka |

The boundaries between them are described in ADR 0001.

The jOOQ classes are generated from the migrations during the build, without a database.

## API

`referenceApi` in the `api` module builds the handler. Its OpenAPI 3.1 document is served at `/openapi.json`; the
approved copy is [`openapi.json`](api/src/test/resources/golden/openapi.json). After an intended change of the API,
approve the new document and review its diff:

```bash
./gradlew :reference-service:api:test -PapproveGolden=true
```

| Request                              | Effect                          |
|--------------------------------------|---------------------------------|
| `POST /orders`                       | places an order                 |
| `GET /orders/{orderId}`              | reads an order                  |
| `POST /orders/{orderId}/cancellation` | cancels a placed order         |
| `POST /orders/{orderId}/payment`     | pays a placed order             |
| `GET /orders/{orderId}/payment`      | reads the payment of an order   |

- Every POST needs an `Idempotency-Key` header and a body of at most 64 KiB. Repeating a request with its key replays
  the response.
- Idempotency is limited. The keys are kept in memory, so they are lost on restart and not shared between instances.
  A response is replayed for 24 hours, less when the store is full (10 000 entries or 64 MiB). A response with a server
  error is not stored: the key can be used again.
- Errors are problem details (RFC 9457) and every response carries an `X-Request-Id`. A method HTTP routing does not
  know is answered, logged and measured like any other wrong method, under the name `PURGE`.
- There is no authentication, so all callers share one idempotency key space. Do not expose the service. It listens on
  `127.0.0.1` unless `HTTP_HOST` says otherwise.

## Observability

One command starts Postgres, Kafka and Grafana in containers and runs the service against them until stopped. It needs
Docker.

```bash
./gradlew :reference-service:app:runLocal
./gradlew :reference-service:app:stopLocal   # removes the containers and their data
```

The API is at `http://127.0.0.1:8080`, Grafana at `http://127.0.0.1:3000`. Place an order, then pay it with the path
of the `Location` header:

```bash
curl -i http://127.0.0.1:8080/orders -H 'Content-Type: application/json' -H 'Idempotency-Key: order-1' \
  -d '{"customerId":"3c9d8b0e-2a3b-4f55-8f6a-9b2d4c1e7a20","lines":[{"sku":"SKU-1","quantity":2,"unitPrice":{"minorUnits":1250,"currency":"EUR"}}]}'
curl -i -X POST http://127.0.0.1:8080/orders/<orderId>/payment -H 'Idempotency-Key: payment-1'
```

With the containers up, [`local/verify-trace.sh`](local/verify-trace.sh) runs the service, pays an order and waits
until its trace is in Grafana; CI runs it on every pull request. It refuses to run while port 8080 is in use, and at the
end stops only the service it started.

- **Traces** of the service `reference-service`: the payment request, its database statements, the publication of each
  event by the relay and its consumption form one trace. An incoming `traceparent` header is continued.
- **Metrics**: `http.server.request.duration`, from which request rate, error rate and duration follow.
- **Logs** are JSON lines on standard output, with `trace_id` and `span_id` where there is a span. They are not exported.

The service exports over OTLP and reads the standard `OTEL_*` variables. An OTLP endpoint holds no credentials: one
with user info, a query, a fragment or any `@` is refused, and credentials belong in `OTEL_EXPORTER_OTLP_HEADERS`.
`OTEL_RESOURCE_ATTRIBUTES` and `OTEL_ENTITIES` are exported and can be logged, so they hold no secrets.

Spans and metrics name requests by route template. The telemetry and the request log never record client addresses, user
agents, raw paths, query strings, request or response bodies, customer ids or the keys and payloads of records. Of the
request headers, two reach them: a valid `X-Request-Id` of the client is logged as the request id, and a valid
`traceparent` is continued, so its trace id is kept and its span id is exported as the parent span id of the server
span. No other header is recorded, `tracestate` of requests and records included.
Of an unhandled request failure and of the failures the relay and the consumer retry, only the exception classes and
stack frames are logged, for the relay and the consumer with the SQL state of the database. No exported span carries an
exception message, stack trace or status description, because a message can quote a value: a failed database statement
keeps its error status, exception type and SQL state.

`DB_URL` has the form `jdbc:postgresql://host[:port]/database[?sslmode=mode]`; anything else is refused, because the
driver logs what it cannot parse. The credentials belong in `DB_USER` and `DB_PASSWORD`. An invalid variable stops the
start without its value being logged. The host, port and database name of an accepted `DB_URL` are not secret: they can
appear in the log of a failed connection and in database spans.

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
- [0003 HTTP API and observability](adr/0003-http-api-and-observability.md)
