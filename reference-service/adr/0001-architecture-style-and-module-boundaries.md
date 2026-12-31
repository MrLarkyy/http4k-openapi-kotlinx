# 0001 Architecture style and module boundaries

## Status

Accepted.

## Context

The reference service handles orders and payments and announces changes as events. It needs a database and a message
broker, but its business rules must be testable without either. It shares a repository with a published library, whose
build must not need Docker or a database and whose artifacts must not depend on the service.

## Options considered

1. **Layered single module.** Least build configuration. The direction of dependencies is only a convention: business
   rules can import database or broker classes and nothing fails.
2. **Ports and adapters in separate modules.** The domain declares the interfaces it needs and other modules implement
   them. A module boundary makes the direction of dependencies checkable by the build. It costs more build files.
3. **Separate services** for orders and payments. Independent deployment, but a payment and its order could no longer
   change in one database transaction, and the example would be mostly about distribution.

## Decision

Ports and adapters in modules of one service:

- `domain` holds the model, the events, the use cases and the ports, and depends on the Kotlin standard library only.
  The use cases stay here because a module of their own would hold only a few small classes.
- `persistence` implements the database ports and depends on `domain`.
- `messaging` connects to the message broker. It depends on `domain` and may depend on `persistence`, never the reverse.
- `api` is the HTTP adapter. It depends on `domain` and calls its use cases, and knows no database or broker.
- `app` wires the adapters, starts the server, the relay and the consumer, and sets up telemetry and logging. No module
  of the service depends on it except the container tests.

## Consequences

- The build fails when `domain` gains a dependency outside Kotlin.
- That check stops libraries only. I/O classes of the JDK, such as `java.io` or `java.net`, can still be used in
  `domain` and are caught in review.
- Database and broker code can be replaced without touching the business rules.
- `messaging` is tied to `persistence`: it cannot be used with another store without more ports.
