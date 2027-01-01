# 0003 HTTP API and observability

## Status

Accepted.

## Context

The service needs an HTTP API whose retries are safe, and one request must be traceable through the outbox and Kafka.
The relay publishes on its own thread after the request has ended. The service has no authentication and handles
customer ids.

## Options considered

Idempotency keys:

- **A table in Postgres.** Survives restarts and works across instances, but needs a schema, expiry and an adapter for a
  service that runs as one instance.
- **In memory.** No moving parts; keys are lost on restart.

Trace context across the outbox:

- **No link.** The publication starts a trace of its own, and one request cannot be followed to its consumer.
- **Inside the event payload.** No schema change, but telemetry becomes part of the event contract.
- **A nullable column of the outbox row.** A small migration; the event stays unchanged.

Server spans:

- **http4k's tracing filter.** Nothing to write, but it always records the client address and the user agent.
- **An own filter.** Records only what is chosen.

## Decision

- The API is an http4k `contract` with a generated OpenAPI document. Its POST routes require an idempotency key, kept in
  an in-memory store for one instance.
- The `traceparent` of the span that stored an event is kept in `outbox_event.trace_parent`. The relay makes it the
  parent of the producer span and sends the producer's context in the `traceparent` header of the record.
- No client data goes into telemetry: spans and metrics carry route templates, never raw paths, client addresses or user
  agents, and an own filter creates the server span.
- Exception messages, stack traces and status descriptions are removed from every span by a wrapper around the span
  exporter, since the JDBC instrumentation records the database's message, which can quote a value. The exception type
  and the SQL state stay.
- An incoming `traceparent` is accepted, so a caller's trace continues through the service.

## Consequences

- A retry after a restart or against another instance is not recognised as one.
- A caller chooses the trace id and the sampled flag of its requests, and can so influence how much is sampled and join
  unrelated requests into one trace. A service open to untrusted callers should drop the header at its edge.
- A missing or invalid `traceparent` starts a new trace and never stops an event from being published or consumed.
- Events stored before the column existed are published without a parent.
