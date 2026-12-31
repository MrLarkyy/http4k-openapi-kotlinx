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
| `messaging`       | relay that publishes the events of the outbox to Kafka                      |
| `container-tests` | tests of the adapters against a real Postgres                               |

Further modules follow the boundaries described in ADR 0001.

The jOOQ classes are generated from the migrations during the build, without a database.

## Build

From the repository root:

```bash
./gradlew :reference-service:domain:check                    # compile, ktlint, tests, dependency check
./gradlew :reference-service:container-tests:containerTest   # tests against Postgres in a container, needs Docker
```

`./gradlew build` includes these modules and needs no Docker: it compiles the container tests but does not run them.

## Architecture decisions

New records start from [the template](adr/template.md).

- [0001 Architecture style and module boundaries](adr/0001-architecture-style-and-module-boundaries.md)
