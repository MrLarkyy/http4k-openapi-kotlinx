# Reference service

A small order and payment service that lives next to the library. It shows how a service can be built around a domain
model that has no framework or I/O dependencies.

It is **not published**: no artifact is built for consumers, and no published module depends on it. The build fails if
either changes.

## Modules

| Module   | Contents                                  |
|----------|-------------------------------------------|
| `domain` | order and payment model and domain events |

Further modules follow the boundaries described in ADR 0001.

## Build

From the repository root:

```bash
./gradlew :reference-service:domain:check   # compile, ktlint, tests, dependency check
```

`./gradlew build` includes these modules.

## Architecture decisions

New records start from [the template](adr/template.md).

- [0001 Architecture style and module boundaries](adr/0001-architecture-style-and-module-boundaries.md)
